package com.orbit.server.domain.campaign.service;

import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.change.CampaignChangeTrigger;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStageTally;
import com.orbit.server.domain.campaign.domain.rollout.StageResults;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.campaign.dto.command.ReportedVehicleCommand;
import com.orbit.server.domain.campaign.dto.result.RolloutJudgeOutcome;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.logging.LogKeys;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 카나리 캠페인을 자동 판정해 실패율이 기준을 넘으면 일시 중지하고, 자동 승격 조건을 모두 충족하면 다음 단계로 올린다. (#161, #193)
 *
 * <p>결과 보고는 다른 컨텍스트의 데이터라 이 서비스가 읽지 않고, 주기적으로 판정을 부르는 쪽이 읽어 인자로 넘긴다. 진행 현황과 같은 방향이다.
 * 체크인 경로에서는 부르지 않는다. (#155)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RolloutAutoJudgeService {

    private final CampaignRepository campaignRepository;
    private final RolloutResultCounter rolloutResultCounter;
    private final RolloutAudienceCounter rolloutAudienceCounter;
    private final Clock clock;

    /**
     * 지금 자동 판정할 캠페인을 고른다. 판정해도 바뀔 일이 없는 캠페인(수동 승격이고 자동 중단 기준이 없거나, 자동 승격이지만 마지막
     * 단계이고 자동 중단 기준이 없는 캠페인)은 결과를 읽지 않도록 뺀다.
     *
     * @return 판정할 캠페인 ID. ID 순서. 없으면 빈 목록
     */
    // 단계 컬렉션을 지연 로딩하므로 조회부터 판정까지 한 트랜잭션으로 묶는다
    @Transactional(readOnly = true)
    public List<Long> findCandidateIds() {
        Instant now = clock.instant();
        return campaignRepository.findAllActiveWithRollout().stream()
                .filter(campaign -> campaign.awaitsRolloutJudgement(now))
                .map(Campaign::getId)
                .toList();
    }

    /**
     * 캠페인을 잠근 뒤 현재 단계의 결과를 세어 판정하고 반영한다. 자동 중단이 자동 승격보다 먼저다.
     *
     * <p>캠페인 행을 커밋할 때까지 잠가 여러 Pod 의 판정과 관리자의 승격·상태 변경·정책 변경이 겹쳐도 순서대로 처리한다. (#191 과 같은
     * 잠금) 잠금을 얻은 뒤의 단계·상태·정책으로 결과를 다시 나누므로, 다른 Pod 가 먼저 승격했다면 넘겨받은 결과는 새 단계에 새로 포함된
     * 차량의 것이 아니라 조건을 충족하지 못한다. 그래서 같은 판정이 두 번 반영되지 않는다.
     *
     * @param campaignId 캠페인 ID
     * @param reported 이 캠페인에 결과를 보고한 차량. 잠금 전에 읽은 값이어도 된다. 그 사이 들어온 보고는 다음 주기에 반영한다
     * @return 반영한 결과
     * @throws BusinessException 캠페인이 없으면 CAMPAIGN_NOT_FOUND
     */
    // 대상 수는 같은 DB 의 집계라 외부 호출이 아니므로 잠금 안에서 센다. 잠금 밖에서 세면 그 사이 승격된 단계의 대상 수를 쓸 수 있다
    @Transactional
    public RolloutJudgeOutcome judge(Long campaignId, List<ReportedVehicleCommand> reported) {
        Campaign campaign = campaignRepository
                .lockById(campaignId)
                .orElseThrow(() -> new BusinessException(CampaignErrorCode.CAMPAIGN_NOT_FOUND));
        Instant now = clock.instant();
        return campaign.getRollout()
                .map(rollout -> judge(campaign, rollout, reported, now))
                .orElse(RolloutJudgeOutcome.STAYED);
    }

    private RolloutJudgeOutcome judge(
            Campaign campaign, CampaignRollout rollout, List<ReportedVehicleCommand> reported, Instant now) {
        // 결과를 나누는 데 쓴 대상 수를 승격할 때 다음 단계 경계 계산에도 그대로 써서, 잠금 안에서 한 번만 센다
        StageAudience audience = rolloutAudienceCounter.count(
                campaign.getCondition().getTarget(), rollout.getPolicy().selector());
        RolloutStageTally tally = rolloutResultCounter.count(campaign, rollout, audience, reported);
        JudgedStage judged = new JudgedStage(rollout.getCurrentStage(), audience, tally.resultsAt(tally.stageCount()));
        return switch (campaign.judgeRollout(judged.results(), now)) {
            case HALT -> halt(campaign, judged, now);
            case PROMOTE -> promote(campaign, judged, now);
            case STAY -> RolloutJudgeOutcome.STAYED;
        };
    }

    private RolloutJudgeOutcome halt(Campaign campaign, JudgedStage judged, Instant now) {
        StageResults results = judged.results();
        campaign.haltAutomatically(results, now);
        // 캠페인에는 마지막 변경만 남으므로 자동 중단 이력은 로그로 남긴다 (#161)
        log.atInfo()
                .addKeyValue(LogKeys.CAMPAIGN_ID, campaign.getId())
                .log(
                        "카나리 캠페인을 일시 중지했습니다: campaignId={}, stage={}, trigger={}, successCount={}, failureCount={}",
                        campaign.getId(),
                        judged.stage(),
                        CampaignChangeTrigger.AUTO,
                        results.succeeded(),
                        results.failed());
        return RolloutJudgeOutcome.HALTED;
    }

    private RolloutJudgeOutcome promote(Campaign campaign, JudgedStage judged, Instant now) {
        StageAudience audience = judged.audience();
        StageResults results = judged.results();
        campaign.promoteAutomatically(audience, results, now);
        // 수동 승격(RolloutPromotionService)과 같은 문구로 남겨 승격 이력을 한 번에 찾게 한다 (#161)
        log.atInfo()
                .addKeyValue(LogKeys.CAMPAIGN_ID, campaign.getId())
                .log(
                        "카나리 단계를 승격했습니다: campaignId={}, fromStage={}, toStage={}, trigger={}, totalCount={},"
                                + " priorityCount={}, successCount={}, failureCount={}",
                        campaign.getId(),
                        judged.stage(),
                        judged.stage() + 1,
                        CampaignChangeTrigger.AUTO,
                        audience.totalCount(),
                        audience.priorityCount(),
                        results.succeeded(),
                        results.failed());
        return RolloutJudgeOutcome.PROMOTED;
    }

    // 판정한 단계와 그때 센 대상 수·결과 수. 반영과 로그가 판정에 쓴 값을 그대로 쓰게 묶어 넘긴다
    private record JudgedStage(int stage, StageAudience audience, StageResults results) {}
}
