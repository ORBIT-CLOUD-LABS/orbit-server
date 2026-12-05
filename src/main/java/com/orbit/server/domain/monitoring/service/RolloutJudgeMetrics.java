package com.orbit.server.domain.monitoring.service;

import com.orbit.server.domain.campaign.dto.result.RolloutJudgeOutcome;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * 카나리 자동 판정의 소요 시간과 결과를 메트릭으로 내보낸다. (#193)
 *
 * <ul>
 *   <li>{@code orbit_campaign_rollout_judge_seconds}: 판정 주기 1회(후보 캠페인 전체)의 소요 시간. 횟수가 늘지 않으면 스케줄러가 멈춘 것이다
 *   <li>{@code orbit_campaign_rollout_judgements_total{outcome}}: 캠페인 하나를 판정한 결과 수. {@code outcome} 은
 *       {@code promoted}·{@code halted}·{@code stayed}·{@code failed}
 * </ul>
 *
 * <p>캠페인 ID 는 라벨로 두지 않는다. 캠페인이 등록될 때마다 시계열이 Pod 수만큼 늘고 줄지 않기 때문이다. 어느 캠페인이 바뀌었는지는 구조화
 * 로그와 진행 현황의 마지막 변경 사유로 본다. 값은 이 Pod 가 판정한 수라 전체는 Pod 를 합쳐 본다.
 */
@Component
class RolloutJudgeMetrics {

    static final String JUDGE_TIMER = "orbit.campaign.rollout.judge";
    static final String JUDGEMENTS = "orbit.campaign.rollout.judgements";
    static final String OUTCOME_TAG = "outcome";
    static final String FAILED = "failed";

    private final Timer judgeTimer;
    private final Map<RolloutJudgeOutcome, Counter> outcomeCounters;
    private final Counter failureCounter;

    // 한 번도 일어나지 않은 결과도 0 으로 내보내도록 미리 등록한다. 없다가 생긴 시계열은 첫 증가가 rate()·increase() 에 잡히지 않는다
    RolloutJudgeMetrics(MeterRegistry registry) {
        this.judgeTimer = Timer.builder(JUDGE_TIMER)
                .description("카나리 자동 판정 주기 1회의 소요 시간. 판정할 캠페인이 없는 주기도 기록한다")
                .register(registry);
        this.outcomeCounters = Arrays.stream(RolloutJudgeOutcome.values())
                .collect(Collectors.toUnmodifiableMap(
                        Function.identity(),
                        outcome -> counterOf(registry, outcome.name().toLowerCase(Locale.ROOT))));
        this.failureCounter = counterOf(registry, FAILED);
    }

    /**
     * 판정 주기 1회를 돌리며 소요 시간을 잰다. 실패해도 기록한다.
     *
     * @param judgeAll 후보 캠페인 전체를 판정하는 작업
     */
    void recordRun(Runnable judgeAll) {
        judgeTimer.record(judgeAll);
    }

    /**
     * @param outcome 캠페인 하나를 판정해 반영한 결과
     */
    void count(RolloutJudgeOutcome outcome) {
        outcomeCounters.get(outcome).increment();
    }

    /** 캠페인 하나의 판정이 예외로 끝났거나, 판정할 캠페인을 읽지 못해 그 주기에 한 건도 판정하지 못했다. */
    void countFailure() {
        failureCounter.increment();
    }

    private static Counter counterOf(MeterRegistry registry, String outcome) {
        return Counter.builder(JUDGEMENTS)
                .description("카나리 자동 판정 결과 수. 캠페인 하나를 한 번 판정할 때마다 세고, 후보 조회에 실패한 주기는 failed 로 한 번 센다")
                .tag(OUTCOME_TAG, outcome)
                .register(registry);
    }
}
