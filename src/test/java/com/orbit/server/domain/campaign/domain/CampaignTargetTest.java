package com.orbit.server.domain.campaign.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.domain.shared.VehicleAttributes;
import com.orbit.server.global.error.InvalidValueException;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CampaignTargetTest {

    @Test
    @DisplayName("CAMPAIGN-REQ-001: HW 버전·지역·생산 공장을 생략하면 전체 대상으로 생성한다")
    void createsWithoutOptionalTargets() {
        assertThatCode(() -> new CampaignTarget("model-a", null, null, null)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 대상 차종이 없으면 거부한다")
    void rejectsMissingModel() {
        assertThatThrownBy(() -> new CampaignTarget(" ", Set.of(), Set.of(), Set.of()))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 빈 HW 버전 값이 있으면 거부한다")
    void rejectsBlankHwVersion() {
        assertThatThrownBy(() -> new CampaignTarget("model-a", Set.of(""), Set.of(), Set.of()))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 빈 생산 공장 값이 있거나 50자를 넘으면 거부한다")
    void rejectsInvalidFactory() {
        assertThatThrownBy(() -> new CampaignTarget("model-a", Set.of(), Set.of(), Set.of(" ")))
                .isInstanceOf(InvalidValueException.class);
        assertThatThrownBy(() -> new CampaignTarget("model-a", Set.of(), Set.of(), Set.of("f".repeat(51))))
                .isInstanceOf(InvalidValueException.class);
    }

    // 응답 변환용 읽기 getter 라 요구사항 ID 가 없다
    @Test
    @DisplayName("대상 HW 버전·지역·생산 공장은 밖에서 바꿀 수 없다")
    void exposesUnmodifiableTargets() {
        CampaignTarget target = new CampaignTarget("model-a", Set.of("hw-1"), Set.of("KR"), Set.of("factory-1"));

        assertThat(target.getHwVersions()).containsExactly("hw-1");
        assertThat(target.getRegions()).containsExactly("KR");
        assertThat(target.getFactories()).containsExactly("factory-1");
        assertThatThrownBy(() -> target.getHwVersions().add("hw-2")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> target.getRegions().add("US")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> target.getFactories().add("factory-2"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 차종이 같고 HW 버전·지역·생산 공장이 대상에 들면 대상이다")
    void includesMatchingVehicle() {
        CampaignTarget target =
                new CampaignTarget("model-a", Set.of("hw-1", "hw-2"), Set.of("KR"), Set.of("factory-1", "factory-2"));

        assertThat(target.includes(vehicle("model-a", "hw-2", "KR", "factory-2")))
                .isTrue();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: HW 버전·지역·생산 공장을 생략한 캠페인은 차종만 같으면 대상이다")
    void includesAnyWhenTargetsOmitted() {
        CampaignTarget target = new CampaignTarget("model-a", null, null, null);

        assertThat(target.includes(vehicle("model-a", "hw-9", "US", "factory-9")))
                .isTrue();
    }

    @ParameterizedTest
    @CsvSource({
        "model-b, hw-1, KR, factory-1",
        "model-a, hw-3, KR, factory-1",
        "model-a, hw-1, US, factory-1",
        "model-a, hw-1, KR, factory-3"
    })
    @DisplayName("VEHICLE-POL-001: 차종·HW 버전·지역·생산 공장 중 하나라도 다르면 대상이 아니다")
    void excludesVehicleOutOfTarget(String model, String hwVersion, String region, String factory) {
        CampaignTarget target =
                new CampaignTarget("model-a", Set.of("hw-1", "hw-2"), Set.of("KR"), Set.of("factory-1", "factory-2"));

        assertThat(target.includes(vehicle(model, hwVersion, region, factory))).isFalse();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 생산 공장을 모르는(UNKNOWN) 차량은 공장 조건이 있는 캠페인의 대상이 아니다")
    void excludesUnknownFactoryWhenFactoriesSpecified() {
        CampaignTarget target = new CampaignTarget("model-a", null, null, Set.of("factory-1"));

        assertThat(target.includes(vehicle("model-a", "hw-1", "KR", "UNKNOWN"))).isFalse();
    }

    private VehicleAttributes vehicle(String model, String hwVersion, String region, String factory) {
        return new VehicleAttributes(model, hwVersion, region, factory);
    }
}
