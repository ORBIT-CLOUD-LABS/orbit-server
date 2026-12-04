package com.orbit.server.domain.campaign.domain.rollout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AutoPromotionProgressTest {

    // 성공률 90% 이상, 보고 10건 이상, 단계 시작 뒤 60분
    private static final AutoPromotionCondition CONDITION = new AutoPromotionCondition(90, 10, 60);
    private static final StageResults MET_RESULTS = new StageResults(9, 1);
    private static final Duration MET_ELAPSED = Duration.ofMinutes(60);

    @Test
    @DisplayName("#192: 성공률·보고 수·대기 시간을 모두 충족하면 승격 조건을 충족한다")
    void satisfiedWhenAllMet() {
        AutoPromotionProgress progress = new AutoPromotionProgress(CONDITION, MET_RESULTS, MET_ELAPSED);

        assertThat(progress.successRateMet()).isTrue();
        assertThat(progress.reportCountMet()).isTrue();
        assertThat(progress.waitMet()).isTrue();
        assertThat(progress.satisfied()).isTrue();
    }

    @Test
    @DisplayName("#192: 성공률이 기준보다 낮으면 충족하지 않는다")
    void notSatisfiedBelowSuccessRate() {
        AutoPromotionProgress progress = new AutoPromotionProgress(CONDITION, new StageResults(8, 2), MET_ELAPSED);

        assertThat(progress.successRateMet()).isFalse();
        assertThat(progress.satisfied()).isFalse();
    }

    @Test
    @DisplayName("#192: 보고 수가 기준보다 적으면 충족하지 않는다")
    void notSatisfiedBelowReportCount() {
        AutoPromotionProgress progress = new AutoPromotionProgress(CONDITION, new StageResults(9, 0), MET_ELAPSED);

        assertThat(progress.reportCountMet()).isFalse();
        assertThat(progress.satisfied()).isFalse();
    }

    @Test
    @DisplayName("#192: 대기 시간이 지나지 않았으면 충족하지 않는다")
    void notSatisfiedBeforeWait() {
        AutoPromotionProgress progress = new AutoPromotionProgress(CONDITION, MET_RESULTS, MET_ELAPSED.minusSeconds(1));

        assertThat(progress.waitMet()).isFalse();
        assertThat(progress.satisfied()).isFalse();
    }

    @Test
    @DisplayName("#192: 지난 시간이 음수면 거부한다")
    void rejectsNegativeElapsed() {
        assertThatThrownBy(() -> new AutoPromotionProgress(CONDITION, MET_RESULTS, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
