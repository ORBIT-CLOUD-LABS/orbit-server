package com.orbit.server.domain.monitoring.dto.projection;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ReportedVehicleTest {

    @ParameterizedTest
    @CsvSource({"SUCCEEDED, true", "FAILED, false"})
    @DisplayName("#192: 성공을 보고한 차량인지 결과 문자열로 판정한다")
    void judgesSucceededByResult(String result, boolean succeeded) {
        assertThat(new ReportedVehicle("vehicle-001", "KR", "factory-1", result).succeeded())
                .isEqualTo(succeeded);
    }
}
