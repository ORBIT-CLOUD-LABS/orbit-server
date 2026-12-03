package com.orbit.server.domain.campaign.domain.rollout.selection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RolloutSelectorTest {

    private static final Long CAMPAIGN_ID = 1L;
    private static final String ULSAN = "ulsan";
    private static final String ASAN = "asan";
    private static final String UNKNOWN = "UNKNOWN";
    // 이슈 예시: 대상 1000대 중 울산 공장 100대
    private static final List<Vehicle> FLEET = IntStream.range(0, 1000)
            .mapToObj(i -> new Vehicle("VIN%05d".formatted(i), "KR", i < 100 ? ULSAN : ASAN))
            .toList();
    private static final StageAudience AUDIENCE = new StageAudience(1000, 100);

    @Test
    @DisplayName("#190: 비율 방식은 어떤 차량도 우선하지 않고 단계 비율이 곧 경계다")
    void ratioHasNoPriorityGroup() {
        RatioSelector selector = new RatioSelector();

        assertAll(
                () -> assertThat(selector.prioritizes("KR", ULSAN)).isFalse(),
                () -> assertThat(selector.cutoffsFor(30, AUDIENCE)).isEqualTo(StageCutoffs.uniform(30)));
    }

    @Test
    @DisplayName("#190: 지역 우선 방식은 고른 지역의 차량만 우선한다")
    void regionPriorityPrioritizesChosenRegions() {
        RegionPrioritySelector selector = new RegionPrioritySelector(Set.of("KR"));

        assertAll(
                () -> assertThat(selector.prioritizes("KR", ULSAN)).isTrue(),
                () -> assertThat(selector.prioritizes("US", ULSAN)).isFalse());
    }

    @Test
    @DisplayName("#190: 공장 우선 방식은 고른 공장의 차량만 우선한다")
    void factoryPriorityPrioritizesChosenFactories() {
        FactoryPrioritySelector selector = new FactoryPrioritySelector(Set.of(ULSAN));

        assertAll(
                () -> assertThat(selector.prioritizes("KR", ULSAN)).isTrue(),
                () -> assertThat(selector.prioritizes("KR", ASAN)).isFalse());
    }

    @Test
    @DisplayName("#190: 공장이 UNKNOWN 인 차량은 우선 값으로 골랐더라도 공장 우선 그룹에 들지 않는다")
    void unknownFactoryIsNeverPrioritized() {
        FactoryPrioritySelector selector = new FactoryPrioritySelector(Set.of(ULSAN, UNKNOWN));

        assertThat(selector.prioritizes("KR", UNKNOWN)).isFalse();
    }

    @Test
    @DisplayName("#190: 공장 우선 1단계(5%)는 울산 차량에서만 약 50대를 채운다")
    void firstStageFillsOnlyPriorityGroup() {
        Set<Vehicle> included = includedAt(5);

        assertAll(
                () -> assertThat(included).allMatch(vehicle -> vehicle.factory().equals(ULSAN)),
                // 버킷은 해시라 정확히 50대가 아니다. 100대 중 절반의 표준편차가 5대라 ±15대는 우연히 벗어나지 않는다
                () -> assertThat(included).hasSizeBetween(35, 65));
    }

    @Test
    @DisplayName("#190: 공장 우선 2단계(30%)는 울산 차량 전체와 나머지 약 200대를 채운다")
    void secondStageFillsRestAfterPriorityGroup() {
        Set<Vehicle> included = includedAt(30);

        assertAll(
                () -> assertThat(included.stream()
                                .filter(vehicle -> vehicle.factory().equals(ULSAN)))
                        .hasSize(100),
                () -> assertThat(included.stream()
                                .filter(vehicle -> vehicle.factory().equals(ASAN)))
                        .hasSizeBetween(170, 230));
    }

    @Test
    @DisplayName("#190: 마지막 단계(100%)는 모든 차량을 채운다")
    void lastStageIncludesEveryone() {
        assertThat(includedAt(100)).hasSameSizeAs(FLEET);
    }

    @Test
    @DisplayName("#190: 단계가 오르면 이전 단계에 포함된 차량이 그대로 포함된다")
    void keepsIncludedVehiclesAsStageRises() {
        assertAll(
                () -> assertThat(includedAt(30)).containsAll(includedAt(5)),
                () -> assertThat(includedAt(100)).containsAll(includedAt(30)));
    }

    private static Set<Vehicle> includedAt(int cumulativePercent) {
        FactoryPrioritySelector selector = new FactoryPrioritySelector(Set.of(ULSAN));
        StageCutoffs cutoffs = selector.cutoffsFor(cumulativePercent, AUDIENCE);
        return FLEET.stream()
                .filter(vehicle -> cutoffs.includes(
                        RolloutBucket.of(CAMPAIGN_ID, vehicle.externalId()),
                        selector.prioritizes(vehicle.region(), vehicle.factory())))
                .collect(Collectors.toSet());
    }

    private record Vehicle(String externalId, String region, String factory) {}
}
