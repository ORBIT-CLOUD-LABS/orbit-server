package com.orbit.server.domain.campaign.domain.rollout;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.global.error.InvalidValueException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AutoPromotionConditionTest {

    @ParameterizedTest
    @CsvSource({"1, 1, 0", "100, 1, 0", "95, 10, 60"})
    @DisplayName("CAMPAIGN-REQ-001(#189): 성공률 1~100, 보고 수 1 이상, 대기 시간 0 이상이면 생성한다")
    void createsWithinRange(int successRate, int reportCount, int waitMinutes) {
        assertThatCode(() -> new AutoPromotionCondition(successRate, reportCount, waitMinutes))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({"0, 1, 0", "101, 1, 0", "95, 0, 0", "95, 1, -1"})
    @DisplayName("CAMPAIGN-REQ-001(#189): 값이 허용 범위 밖이면 거부한다")
    void rejectsOutOfRange(int successRate, int reportCount, int waitMinutes) {
        assertThatThrownBy(() -> new AutoPromotionCondition(successRate, reportCount, waitMinutes))
                .isInstanceOf(InvalidValueException.class);
    }
}
