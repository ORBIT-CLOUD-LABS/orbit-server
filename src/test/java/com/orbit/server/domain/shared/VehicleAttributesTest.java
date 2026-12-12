package com.orbit.server.domain.shared;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class VehicleAttributesTest {

    @ParameterizedTest
    @CsvSource(
            value = {
                "NULL, hw-1, KR, factory-1, model",
                "model-a, NULL, KR, factory-1, hwVersion",
                "model-a, hw-1, NULL, factory-1, region",
                "model-a, hw-1, KR, NULL, factory"
            },
            nullValues = "NULL")
    @DisplayName("VEHICLE-POL-001: 속성 중 하나라도 비어 있으면 만들 수 없다")
    void rejectsMissingAttribute(String model, String hwVersion, String region, String factory, String missing) {
        assertThatThrownBy(() -> new VehicleAttributes(model, hwVersion, region, factory))
                .isInstanceOf(NullPointerException.class)
                .hasMessage(missing);
    }
}
