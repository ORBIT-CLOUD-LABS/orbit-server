package com.orbit.server.domain.update.service;

import com.orbit.server.domain.shared.FailureReason;
import com.orbit.server.domain.update.domain.UpdateOutcome;
import com.orbit.server.domain.update.domain.UpdateStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * 차량이 보고한 업데이트 결과를 성공과 실패 사유별로, 버린 보고를 버린 사유별로 세어 메트릭으로 내보낸다. (#248, #276)
 *
 * <ul>
 *   <li>{@code orbit_update_results_total{result, failure_reason}}: 기록한 업데이트 결과 수. {@code result} 는
 *       {@code succeeded}·{@code failed}, {@code failure_reason} 은 {@link FailureReason} 값의 소문자이고 성공은 {@code none}
 *   <li>{@code orbit_update_results_dropped_total{reason}}: 기록하지 않고 버린 업데이트 결과 수. {@code reason} 은 형식이 틀린
 *       보고 {@code invalid_report}, 없는 캠페인의 보고 {@code campaign_not_found}
 * </ul>
 *
 * <p>실패한 차량 수가 아니라 보고된 결과 수다. 같은 차량이 같은 결과를 다시 보내면 그만큼 늘어난다.
 *
 * <p>캠페인 ID·차량 ID 는 라벨로 두지 않는다. 캠페인이 등록될 때마다 시계열이 Pod 수만큼 늘고 줄지 않기 때문이다. 캠페인별·차량별로는
 * 구조화 로그로 본다. 값은 이 Pod 가 기록한 수라 전체는 {@code sum by (result, failure_reason)}·{@code sum by (reason)} 로 합쳐
 * 본다.
 */
@Component
class UpdateResultMetrics {

    static final String RESULTS = "orbit.update.results";
    static final String RESULT_TAG = "result";
    static final String FAILURE_REASON_TAG = "failure_reason";
    static final String NO_FAILURE_REASON = "none";

    static final String DROPPED = "orbit.update.results.dropped";
    static final String DROP_REASON_TAG = "reason";

    /** 업데이트 결과를 기록하지 않고 버린 사유. 태그 값은 소문자 이름이다 */
    enum DropReason {
        INVALID_REPORT,
        CAMPAIGN_NOT_FOUND
    }

    private final Counter succeededCounter;
    private final Map<FailureReason, Counter> failedCounters;
    private final Map<DropReason, Counter> droppedCounters;

    // 한 번도 일어나지 않은 조합도 0 으로 내보내도록 미리 등록한다. 없다가 생긴 시계열은 첫 증가가 rate()·increase() 에 잡히지 않는다
    UpdateResultMetrics(MeterRegistry registry) {
        this.succeededCounter = counterOf(registry, UpdateStatus.SUCCEEDED, NO_FAILURE_REASON);
        this.failedCounters = Arrays.stream(FailureReason.values())
                .collect(Collectors.toUnmodifiableMap(
                        Function.identity(), reason -> counterOf(registry, UpdateStatus.FAILED, tagValueOf(reason))));
        this.droppedCounters = Arrays.stream(DropReason.values())
                .collect(Collectors.toUnmodifiableMap(
                        Function.identity(), reason -> droppedCounterOf(registry, reason)));
    }

    /**
     * @param outcome 기록한 업데이트 결과
     */
    void count(UpdateOutcome outcome) {
        if (outcome.status() == UpdateStatus.SUCCEEDED) {
            succeededCounter.increment();
            return;
        }
        failedCounters.get(outcome.failure().reason()).increment();
    }

    /**
     * @param reason 업데이트 결과를 버린 사유
     */
    void countDropped(DropReason reason) {
        droppedCounters.get(reason).increment();
    }

    private static String tagValueOf(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static Counter counterOf(MeterRegistry registry, UpdateStatus status, String failureReason) {
        return Counter.builder(RESULTS)
                .description("기록한 업데이트 결과 수. 형식이 틀렸거나 캠페인이 없어 버린 보고는 세지 않는다")
                .tag(RESULT_TAG, tagValueOf(status))
                .tag(FAILURE_REASON_TAG, failureReason)
                .register(registry);
    }

    private static Counter droppedCounterOf(MeterRegistry registry, DropReason reason) {
        return Counter.builder(DROPPED)
                .description("기록하지 않고 버린 업데이트 결과 수")
                .tag(DROP_REASON_TAG, tagValueOf(reason))
                .register(registry);
    }
}
