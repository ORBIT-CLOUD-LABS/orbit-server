package com.orbit.server.domain.campaign.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.domain.campaign.domain.rollout.selection.RatioSelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageCutoffs;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageGate;
import com.orbit.server.domain.shared.VehicleAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TargetingRuleTest {

    private static final Long CAMPAIGN_ID = 1L;
    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final CampaignCondition CONDITION = new CampaignCondition(
            new CampaignTarget("model-a", Set.of("hw-1", "hw-2"), Set.of("KR"), Set.of("factory-1", "factory-2")),
            new VersionRange("1.0.0", "1.0.9"),
            new CampaignPeriod(START, START.plus(Duration.ofDays(1))));
    private static final TargetingRule RULE = new TargetingRule(CAMPAIGN_ID, CONDITION, StageGate.all());
    private static final String VEHICLE_ID = "vehicle-001";

    @Test
    @DisplayName("VEHICLE-POL-001: 차종·HW·지역·현재 버전 범위·적용 기간을 모두 만족하면 대상이다")
    void admitsVehicleMatchingAllConditions() {
        assertThat(RULE.admits(VEHICLE_ID, vehicleOf("hw-1", "1.0.5"), START)).isTrue();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 대상 HW 버전이 아니면 대상이 아니다")
    void rejectsVehicleOutOfTarget() {
        assertThat(RULE.admits(VEHICLE_ID, vehicleOf("hw-3", "1.0.5"), START)).isFalse();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 현재 버전이 범위 밖이면 대상이 아니다")
    void rejectsVehicleWithVersionOutOfRange() {
        assertThat(RULE.admits(VEHICLE_ID, vehicleOf("hw-1", "1.0.10"), START)).isFalse();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 적용 기간 밖이면 대상이 아니다")
    void rejectsVehicleOutOfPeriod() {
        assertThat(RULE.admits(VEHICLE_ID, vehicleOf("hw-1", "1.0.5"), START.minusMillis(1)))
                .isFalse();
    }

    @Test
    @DisplayName("#190: 카나리 정책 없는 캠페인은 모든 차량이 현재 단계에 포함된다")
    void admitsEveryVehicleWithoutRollout() {
        assertThat(IntStream.range(0, 100).mapToObj(index -> "vehicle-" + index))
                .allMatch(vehicleId -> RULE.admits(vehicleId, vehicleOf("hw-1", "1.0.5"), START));
    }

    @Test
    @DisplayName("#190: 카나리 현재 단계 밖 차량은 대상 조건을 만족해도 대상이 아니다")
    void rejectsVehicleOutsideCurrentStage() {
        TargetingRule firstStage =
                new TargetingRule(CAMPAIGN_ID, CONDITION, new StageGate(new RatioSelector(), StageCutoffs.uniform(1)));
        String outside = IntStream.range(0, 1000)
                .mapToObj(index -> "vehicle-" + index)
                .filter(vehicleId -> RolloutBucket.of(CAMPAIGN_ID, vehicleId).value() >= RolloutBucket.SIZE / 100)
                .findFirst()
                .orElseThrow();

        assertThat(firstStage.admits(outside, vehicleOf("hw-1", "1.0.5"), START))
                .isFalse();
    }

    private static TargetVehicle vehicleOf(String hwVersion, String currentVersion) {
        return new TargetVehicle(new VehicleAttributes("model-a", hwVersion, "KR", "factory-1"), currentVersion);
    }
}
