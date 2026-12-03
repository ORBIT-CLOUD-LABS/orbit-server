package com.orbit.server.domain.campaign.domain.rollout;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.global.error.InvalidValueException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AutoHaltConditionTest {

    @ParameterizedTest
    @CsvSource({"0, 1", "99, 1", "5, 10"})
    @DisplayName("CAMPAIGN-REQ-001(#189): 실패율 0~99, 보고 수 1 이상이면 생성한다")
    void createsWithinRange(int failureRate, int reportCount) {
        assertThatCode(() -> new AutoHaltCondition(failureRate, reportCount)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({"-1, 1", "100, 1", "5, 0"})
    @DisplayName("CAMPAIGN-REQ-001(#189): 값이 허용 범위 밖이면 거부한다")
    void rejectsOutOfRange(int failureRate, int reportCount) {
        assertThatThrownBy(() -> new AutoHaltCondition(failureRate, reportCount))
                .isInstanceOf(InvalidValueException.class);
    }
}
