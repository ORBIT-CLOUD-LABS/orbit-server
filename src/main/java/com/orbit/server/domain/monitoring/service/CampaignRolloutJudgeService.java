package com.orbit.server.domain.monitoring.service;

import com.orbit.server.domain.campaign.dto.command.ReportedVehicleCommand;
import com.orbit.server.domain.campaign.dto.result.RolloutJudgeOutcome;
import com.orbit.server.domain.campaign.service.RolloutAutoJudgeService;
import com.orbit.server.domain.monitoring.dto.projection.ReportedVehicle;
import com.orbit.server.domain.monitoring.repository.CampaignProgressRepository;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.event.Level;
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
     *
     * @param stopRequested 판정을 돌리는 쪽이 종료 중이면 true. 종료 중에는 남은 캠페인을 판정하지 않고, 끊긴 판정을 실패로 세지 않는다.
     *     끝내지 못한 판정은 다른 Pod 나 다음 기동의 주기에 다시 판정된다
     */
    // 캠페인마다 따로 커밋되도록 전체를 트랜잭션으로 묶지 않는다. 묶으면 캠페인 하나의 실패가 앞선 판정까지 되돌리고,
    // 모든 캠페인의 행 잠금을 마지막 판정이 끝날 때까지 쥔다
    public void judgeAll(BooleanSupplier stopRequested) {
        metrics.recordRun(() -> judgeCandidates(stopRequested));
    }

    // 후보를 읽지 못한 주기는 이미 실패 로그가 남으므로 "후보 0건" 요약을 남기지 않는다
    private void judgeCandidates(BooleanSupplier stopRequested) {
        findCandidateIds(stopRequested).ifPresent(campaignIds -> judgeEach(campaignIds, stopRequested));
    }

    private void judgeEach(List<Long> campaignIds, BooleanSupplier stopRequested) {
        Map<RolloutJudgeOutcome, Integer> outcomes = new EnumMap<>(RolloutJudgeOutcome.class);
        for (RolloutJudgeOutcome outcome : RolloutJudgeOutcome.values()) {
            outcomes.put(outcome, 0);
        }
        int failures = 0;
        for (Long campaignId : campaignIds) {
            // 닫히는 커넥션 풀에 계속 시도해 실패를 쌓지 않는다
            if (stopRequested.getAsBoolean()) {
                log.info("종료 중이라 남은 카나리 자동 판정을 건너뜁니다.");
                return;
            }
            Optional<RolloutJudgeOutcome> outcome = judge(campaignId, stopRequested);
            if (outcome.isPresent()) {
                outcomes.merge(outcome.get(), 1, Integer::sum);
            } else {
                failures++;
            }
        }
        // 마지막 판정이 종료로 끊겼으면 끊긴 판정이 실패 수에 섞이므로 요약을 남기지 않는다
        if (!stopRequested.getAsBoolean()) {
            logSummary(campaignIds.size(), outcomes, failures);
        }
    }

    // 후보를 읽지 못한 주기도 실패로 센다. 세지 않으면 판정이 한 건도 돌지 않는데 주기 횟수만 늘어 정상으로 보인다
    private Optional<List<Long>> findCandidateIds(BooleanSupplier stopRequested) {
        try {
            return Optional.of(rolloutAutoJudgeService.findCandidateIds());
        } catch (RuntimeException e) {
            recordFailure("카나리 자동 판정 후보 조회", stopRequested, e);
            return Optional.empty();
        }
    }

    // 결과 보고는 잠금 전에 읽는다. 차량 수만큼 읽는 동안 캠페인 행을 잠그지 않기 위해서다. 그 사이 들어온 보고는 다음 주기에 반영된다
    private Optional<RolloutJudgeOutcome> judge(Long campaignId, BooleanSupplier stopRequested) {
        try {
            List<ReportedVehicleCommand> reported = campaignProgressRepository.findReportedVehicles(campaignId).stream()
                    .map(ReportedVehicle::toCommand)
                    .toList();
            RolloutJudgeOutcome outcome = rolloutAutoJudgeService.judge(campaignId, reported);
            metrics.count(outcome);
            return Optional.of(outcome);
        } catch (RuntimeException e) {
            // 다음 주기에 다시 판정하므로 던지지 않고, 남은 캠페인을 이어서 판정한다
            recordFailure("카나리 자동 판정(campaignId=" + campaignId + ")", stopRequested, e);
            return Optional.empty();
        }
    }

    // 판정이 돌고 있는지 보도록 주기마다 남긴다. 후보가 없는 주기는 운영에서 할 일이 없었으므로 DEBUG 로 낮춘다
    private void logSummary(int candidates, Map<RolloutJudgeOutcome, Integer> outcomes, int failures) {
        Level level = candidates == 0 ? Level.DEBUG : Level.INFO;
        log.atLevel(level).log("카나리 자동 판정 주기를 마쳤습니다: 후보={}건, 결과={}, 실패={}건", candidates, outcomes, failures);
    }

    // 종료로 끊긴 작업은 장애가 아니므로 실패로 세지 않는다. 배포 때마다 실패 알림이 울리지 않게 한다
    private void recordFailure(String task, BooleanSupplier stopRequested, RuntimeException cause) {
        if (stopRequested.getAsBoolean()) {
            log.info("종료 중이라 끝내지 못했습니다: {}", task);
            return;
        }
        metrics.countFailure();
        log.error("실패했습니다: {}", task, cause);
    }
}
