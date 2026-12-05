package com.orbit.server.domain.monitoring.service;

import com.orbit.server.domain.campaign.dto.command.ReportedVehicleCommand;
import com.orbit.server.domain.campaign.service.RolloutAutoJudgeService;
import com.orbit.server.domain.monitoring.dto.projection.ReportedVehicle;
import com.orbit.server.domain.monitoring.repository.CampaignProgressRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 카나리 캠페인의 결과 보고를 읽어 캠페인에 자동 판정을 맡긴다. 스케줄러가 주기적으로 부른다. (#161, #193)
 *
 * <p>판정 규칙과 반영은 캠페인 컨텍스트의 {@link RolloutAutoJudgeService} 에 있다. 캠페인은 결과 보고를 읽을 수 없어(컨텍스트 순환), 진행
 * 현황({@link CampaignStatsService})과 같이 여기서 읽어 넘긴다. 같은 조회를 쓰므로 판정 수치가 진행 현황 응답과 어긋나지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CampaignRolloutJudgeService {

    private final RolloutAutoJudgeService rolloutAutoJudgeService;
    private final CampaignProgressRepository campaignProgressRepository;
    private final RolloutJudgeMetrics metrics;

    /**
     * 판정할 캠페인을 모두 한 번씩 판정한다. 한 캠페인의 판정이 실패해도 나머지는 계속 판정한다. 실패는 던지지 않고 로그와 지표로 남긴다.
     *
     * <p>여러 Pod 가 같은 주기에 불러도 캠페인마다 한 번만 반영된다. 캠페인 쪽이 행을 잠근 뒤 판정하기 때문이다.
     */
    // 캠페인마다 따로 커밋되도록 전체를 트랜잭션으로 묶지 않는다. 묶으면 캠페인 하나의 실패가 앞선 판정까지 되돌리고,
    // 모든 캠페인의 행 잠금을 마지막 판정이 끝날 때까지 쥔다
    public void judgeAll() {
        metrics.recordRun(this::judgeCandidates);
    }

    private void judgeCandidates() {
        for (Long campaignId : findCandidateIds()) {
            // 종료 중이면 남은 캠페인은 다른 Pod 나 다음 기동의 주기에 맡긴다. 닫히는 커넥션 풀에 계속 시도해 실패를 쌓지 않는다
            if (Thread.currentThread().isInterrupted()) {
                log.info("종료 중이라 남은 카나리 자동 판정을 건너뜁니다.");
                return;
            }
            judge(campaignId);
        }
    }

    // 후보를 읽지 못한 주기도 실패로 센다. 세지 않으면 판정이 한 건도 돌지 않는데 주기 횟수만 늘어 정상으로 보인다
    private List<Long> findCandidateIds() {
        try {
            return rolloutAutoJudgeService.findCandidateIds();
        } catch (RuntimeException e) {
            metrics.countFailure();
            log.error("카나리 자동 판정 후보 조회에 실패했습니다.", e);
            return List.of();
        }
    }

    // 결과 보고는 잠금 전에 읽는다. 차량 수만큼 읽는 동안 캠페인 행을 잠그지 않기 위해서다. 그 사이 들어온 보고는 다음 주기에 반영된다
    private void judge(Long campaignId) {
        try {
            List<ReportedVehicleCommand> reported = campaignProgressRepository.findReportedVehicles(campaignId).stream()
                    .map(ReportedVehicle::toCommand)
                    .toList();
            metrics.count(rolloutAutoJudgeService.judge(campaignId, reported));
        } catch (RuntimeException e) {
            // 종료로 끊긴 판정은 장애가 아니므로 실패로 세지 않는다. 배포 때마다 실패 알림이 울리지 않게 한다
            if (Thread.currentThread().isInterrupted()) {
                log.info("종료 중이라 카나리 자동 판정을 끝내지 못했습니다: campaignId={}", campaignId);
                return;
            }
            // 다음 주기에 다시 판정하므로 던지지 않고, 남은 캠페인을 이어서 판정한다
            metrics.countFailure();
            log.error("카나리 자동 판정에 실패했습니다: campaignId={}", campaignId, e);
        }
    }
}
