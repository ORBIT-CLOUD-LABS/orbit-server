package com.orbit.server.domain.campaign.domain.rollout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StageResultsTest {

    @Test
    @DisplayName("#192: 보고 수는 성공과 실패를 더하고, 성공률은 보고 중 성공 비율이다")
    void countsReportsAndSuccessRate() {
        StageResults results = new StageResults(3, 1);

        assertThat(results.reportCount()).isEqualTo(4);
        assertThat(results.successRate()).hasValue(75.0);
    }

    @Test
    @DisplayName("#192: 보고가 없으면 성공률이 없고 어떤 기준도 충족하지 않는다")
    void hasNoSuccessRateWithoutReports() {
        StageResults results = new StageResults(0, 0);

        assertThat(results.successRate()).isEmpty();
        assertThat(results.successRateAtLeast(1)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"19, 1, 95, true", "18, 2, 95, false", "2, 1, 67, false", "2, 1, 66, true"})
    @DisplayName("#192: 성공률이 기준 이상인지 정수로 비교한다")
    void comparesSuccessRateWithoutRoundingError(long succeeded, long failed, int percent, boolean met) {
        assertThat(new StageResults(succeeded, failed).successRateAtLeast(percent))
                .isEqualTo(met);
    }

    @ParameterizedTest
    @CsvSource({"8, 2, 20, false", "7, 3, 20, true", "2, 1, 33, true", "2, 1, 34, false", "0, 0, 0, false"})
    @DisplayName("#193: 실패율이 기준을 넘는지 정수로 비교하고, 기준과 같거나 보고가 없으면 넘지 않은 것이다")
    void comparesFailureRateWithoutRoundingError(long succeeded, long failed, int percent, boolean over) {
        assertThat(new StageResults(succeeded, failed).failureRateOver(percent)).isEqualTo(over);
    }

    @ParameterizedTest
    @CsvSource({"-1, 0", "0, -1"})
    @DisplayName("#192: 결과 수가 음수면 거부한다")
    void rejectsNegativeCounts(long succeeded, long failed) {
        assertThatThrownBy(() -> new StageResults(succeeded, failed)).isInstanceOf(IllegalArgumentException.class);
    }
}
