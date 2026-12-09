package com.orbit.server.domain.update.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.domain.shared.FailureReason;
import com.orbit.server.domain.update.domain.UpdateFailure;
import com.orbit.server.domain.update.domain.UpdateOutcome;
import com.orbit.server.domain.update.domain.UpdateStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class UpdateResultMetricsTest {

    private static final Instant FINISHED_AT = Instant.parse("2026-10-01T12:00:00Z");

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final UpdateResultMetrics metrics = new UpdateResultMetrics(registry);

    @Test
    @DisplayName("한 번도 기록하지 않은 성공·실패 사유 조합도 모두 0 으로 등록한다")
    void registersEveryCombinationAsZero() {
        assertThat(registry.get(UpdateResultMetrics.RESULTS).counters())
                .hasSize(FailureReason.values().length + 1)
                .allSatisfy(counter -> assertThat(counter.count()).isZero());
    }

    @Test
    @DisplayName("성공을 세면 succeeded·none 시계열만 1 늘어난다")
    void countsSucceeded() {
        metrics.count(new UpdateOutcome(UpdateStatus.SUCCEEDED, null, FINISHED_AT, null));

        assertThat(succeeded()).isEqualTo(1);
        assertThat(totalCount()).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(FailureReason.class)
    @DisplayName("실패를 세면 그 실패 사유의 시계열만 1 늘어난다")
    void countsFailedByReason(FailureReason reason) {
        metrics.count(new UpdateOutcome(UpdateStatus.FAILED, new UpdateFailure(reason, null), FINISHED_AT, null));

        assertThat(failed(reason)).isEqualTo(1);
        assertThat(totalCount()).isEqualTo(1);
    }

    private double succeeded() {
        return registry.get(UpdateResultMetrics.RESULTS)
                .tag(UpdateResultMetrics.RESULT_TAG, "succeeded")
                .tag(UpdateResultMetrics.FAILURE_REASON_TAG, UpdateResultMetrics.NO_FAILURE_REASON)
                .counter()
                .count();
    }

    private double failed(FailureReason reason) {
        return registry.get(UpdateResultMetrics.RESULTS)
                .tag(UpdateResultMetrics.RESULT_TAG, "failed")
                .tag(UpdateResultMetrics.FAILURE_REASON_TAG, reason.name().toLowerCase(Locale.ROOT))
                .counter()
                .count();
    }

    private double totalCount() {
        return registry.get(UpdateResultMetrics.RESULTS).counters().stream()
                .mapToDouble(Counter::count)
                .sum();
    }
}
