package com.orbit.server.domain.campaign.service;

import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.change.CampaignChangeTrigger;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.campaign.dto.result.CampaignDetail;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.error.InvalidValueException;
import com.orbit.server.global.logging.LogKeys;
import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자가 카나리 캠페인을 다음 단계로 승격한다. 승격 방식이 자동이어도 수동으로 승격할 수 있다. (#161)
 *
 * <p>응답이 캠페인 상세와 같은 형식이라 상세 변환은 {@link CampaignDetailService} 에 맡긴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RolloutPromotionService {

    private final CampaignRepository campaignRepository;
    private final RolloutAudienceCounter rolloutAudienceCounter;
    private final CampaignDetailService campaignDetailService;
    private final Clock clock;

    /**
     * 캠페인을 잠근 뒤 확인 → 다음 단계 대상 수 집계 → 승격 순서로 처리한다.
     *
     * <p>캠페인 행을 커밋할 때까지 잠가 여러 Pod 에서 승격·상태 변경·자동 판정(#193)이 겹쳐도 순서대로 처리한다. 잠금을 얻은 뒤 지금 단계가
     * 요청한 단계인지 다시 보므로, 같은 단계에서 들어온 승격은 한 번만 반영된다.
     *
     * @param campaignId 캠페인 ID
     * @param fromStage 관리자가 보고 승격하려는 현재 단계
     * @return 승격한 캠페인 상세
     * @throws BusinessException 캠페인이 없으면 CAMPAIGN_NOT_FOUND, 카나리 정책이 없으면 ROLLOUT_NOT_CONFIGURED, 활성이고 적용 기간
     *     안이 아니면 CAMPAIGN_NOT_PROMOTABLE, 지금 단계가 요청한 단계가 아니면 ROLLOUT_STAGE_CHANGED, 마지막 단계면
     *     ROLLOUT_LAST_STAGE
     * @throws InvalidValueException 요청한 단계가 정책의 단계 수보다 큰 경우
     */
    // 잠금을 커밋까지 유지하고, 변경 감지로 저장한 단계를 같은 영속성 컨텍스트에서 상세로 읽도록 한 트랜잭션으로 묶는다.
    // 대상 수는 같은 DB 의 집계라 외부 호출이 아니므로 잠금 안에서 센다. 잠금 밖에서 세면 그 사이 승격된 단계의 대상 수를 쓸 수 있다
    @Transactional
    public CampaignDetail promote(Long campaignId, int fromStage) {
        Campaign campaign = campaignRepository
                .lockById(campaignId)
                .orElseThrow(() -> new BusinessException(CampaignErrorCode.CAMPAIGN_NOT_FOUND));
        Instant now = clock.instant();
        CampaignRollout rollout = requirePromotable(campaign, fromStage, now);
        StageAudience audience = rolloutAudienceCounter.count(
                campaign.getCondition().getTarget(), rollout.getPolicy().selector());
        campaign.promote(audience, now);
        // 캠페인에는 마지막 변경만 남으므로 승격 이력은 로그로 남긴다 (#161)
        log.atInfo()
                .addKeyValue(LogKeys.CAMPAIGN_ID, campaignId)
                .log(
                        "카나리 단계를 승격했습니다: campaignId={}, fromStage={}, toStage={}, trigger={}, totalCount={},"
                                + " priorityCount={}",
                        campaignId,
                        fromStage,
                        rollout.getCurrentStage(),
                        CampaignChangeTrigger.MANUAL,
                        audience.totalCount(),
                        audience.priorityCount());
        return campaignDetailService.getById(campaignId);
    }

    // 단계가 바뀌었는지를 마지막 단계보다 먼저 본다. 화면이 본 단계에서 이미 마지막까지 올라갔다면 단계가 바뀐 것이 더 정확한 이유다
    private static CampaignRollout requirePromotable(Campaign campaign, int fromStage, Instant now) {
        CampaignRollout rollout = campaign.getRollout()
                .orElseThrow(() -> new BusinessException(CampaignErrorCode.ROLLOUT_NOT_CONFIGURED));
        // 정책에 없는 단계는 바뀐 단계가 아니라 잘못된 입력이다. 409 로 답하면 클라이언트가 같은 값으로 다시 시도한다
        if (!rollout.getPolicy().hasStage(fromStage)) {
            throw new InvalidValueException("카나리 정책에 없는 단계입니다: " + fromStage);
        }
        if (!campaign.isActiveAt(now)) {
            throw new BusinessException(CampaignErrorCode.CAMPAIGN_NOT_PROMOTABLE);
        }
        if (rollout.getCurrentStage() != fromStage) {
            throw new BusinessException(CampaignErrorCode.ROLLOUT_STAGE_CHANGED);
        }
        if (!rollout.hasNextStage()) {
            throw new BusinessException(CampaignErrorCode.ROLLOUT_LAST_STAGE);
        }
        return rollout;
    }
}
