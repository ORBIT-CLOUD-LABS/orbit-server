package com.orbit.server.domain.update.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.domain.shared.FailureReason;
import com.orbit.server.domain.update.domain.UpdateFailure;
import com.orbit.server.domain.update.domain.UpdateOutcome;
import com.orbit.server.domain.update.domain.UpdateStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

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

        assertThat(count("succeeded", "none")).isEqualTo(1);
        assertThat(totalCount()).isEqualTo(1);
    }

    // 태그 값은 Grafana 쿼리가 그대로 쓰므로 변환 규칙을 다시 구현하지 않고 기대값을 적어 둔다
    @ParameterizedTest
    @CsvSource({
        "DOWNLOAD_FAILED, download_failed",
        "HASH_MISMATCH, hash_mismatch",
        "SIGNATURE_INVALID, signature_invalid",
        "DOWNGRADE_REJECTED, downgrade_rejected",
        "INSTALL_FAILED, install_failed"
    })
    @DisplayName("실패를 세면 그 실패 사유의 시계열만 1 늘어난다")
    void countsFailedByReason(FailureReason reason, String failureReasonTag) {
        metrics.count(new UpdateOutcome(UpdateStatus.FAILED, new UpdateFailure(reason, null), FINISHED_AT, null));

        assertThat(count("failed", failureReasonTag)).isEqualTo(1);
        assertThat(totalCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("한 번도 버리지 않은 사유도 모두 0 으로 등록한다")
    void registersEveryDropReasonAsZero() {
        assertThat(registry.get(UpdateResultMetrics.DROPPED).counters())
                .hasSize(UpdateResultMetrics.DropReason.values().length)
                .allSatisfy(counter -> assertThat(counter.count()).isZero());
    }

    // 태그 값은 Grafana 쿼리가 그대로 쓰므로 변환 규칙을 다시 구현하지 않고 기대값을 적어 둔다
    @ParameterizedTest
    @CsvSource({"INVALID_REPORT, invalid_report", "CAMPAIGN_NOT_FOUND, campaign_not_found"})
    @DisplayName("버린 보고를 세면 그 사유의 시계열만 1 늘고 기록한 결과 수는 그대로다")
    void countsDroppedByReason(UpdateResultMetrics.DropReason reason, String reasonTag) {
        metrics.countDropped(reason);

        assertThat(droppedCount(reasonTag)).isEqualTo(1);
        assertThat(registry.get(UpdateResultMetrics.DROPPED).counters().stream()
                        .mapToDouble(Counter::count)
                        .sum())
                .isEqualTo(1);
        assertThat(totalCount()).isZero();
    }

    private double droppedCount(String reason) {
        return registry.get(UpdateResultMetrics.DROPPED)
                .tag(UpdateResultMetrics.DROP_REASON_TAG, reason)
                .counter()
                .count();
    }

    private double count(String result, String failureReason) {
        return registry.get(UpdateResultMetrics.RESULTS)
                .tag(UpdateResultMetrics.RESULT_TAG, result)
                .tag(UpdateResultMetrics.FAILURE_REASON_TAG, failureReason)
                .counter()
                .count();
    }

    private double totalCount() {
        return registry.get(UpdateResultMetrics.RESULTS).counters().stream()
                .mapToDouble(Counter::count)
                .sum();
    }
}
