package com.orbit.server.domain.campaign.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.rollout.selection.FactoryPrioritySelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.RatioSelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.RegionPrioritySelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.vehicle.domain.Vehicle;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import com.orbit.server.domain.vehicle.repository.VehicleRepository;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class RolloutAudienceCounterTest {

    private static final CampaignTarget ALL_OF_MODEL_A = new CampaignTarget("model-a", Set.of(), Set.of(), Set.of());

    @Autowired
    private RolloutAudienceCounter counter;

    @Autowired
    private VehicleRepository vehicleRepository;

    // model-a: KR·ulsan 2대, US·ulsan 1대, KR·asan 1대, KR·UNKNOWN 1대 / model-b: KR·ulsan 1대
    @BeforeEach
    void saveVehicles() {
        List.of(
                        new VehicleSpec("model-a", "hw-1", "KR", "ulsan"),
                        new VehicleSpec("model-a", "hw-2", "KR", "ulsan"),
                        new VehicleSpec("model-a", "hw-1", "US", "ulsan"),
                        new VehicleSpec("model-a", "hw-1", "KR", "asan"),
                        new VehicleSpec("model-a", "hw-1", "KR", "UNKNOWN"),
                        new VehicleSpec("model-b", "hw-1", "KR", "ulsan"))
                .forEach(spec -> vehicleRepository.save(
                        new Vehicle(new VehicleExternalId("vehicle-" + UUID.randomUUID()), spec)));
    }

    @Test
    @DisplayName("#190: 비율 방식은 대상 차량을 세고 우선 그룹은 없다")
    void countsTotalForRatio() {
        assertThat(counter.count(ALL_OF_MODEL_A, new RatioSelector())).isEqualTo(new StageAudience(5, 0));
    }

    @Test
    @DisplayName("#190: 지역 우선 방식은 고른 지역의 차량을 우선 그룹으로 센다")
    void countsPriorityRegion() {
        assertThat(counter.count(ALL_OF_MODEL_A, new RegionPrioritySelector(Set.of("US"))))
                .isEqualTo(new StageAudience(5, 1));
    }

    @Test
    @DisplayName("#190: 공장 우선 방식은 UNKNOWN 공장을 우선 그룹에 넣지 않는다")
    void excludesUnknownFactoryFromPriorityGroup() {
        assertThat(counter.count(ALL_OF_MODEL_A, new FactoryPrioritySelector(Set.of("ulsan", "UNKNOWN"))))
                .isEqualTo(new StageAudience(5, 3));
    }

    @Test
    @DisplayName("#190: 캠페인 대상 조건에 맞는 차량만 센다")
    void countsOnlyCampaignTargets() {
        CampaignTarget krHw1 = new CampaignTarget("model-a", Set.of("hw-1"), Set.of("KR"), Set.of());

        assertThat(counter.count(krHw1, new FactoryPrioritySelector(Set.of("ulsan"))))
                .isEqualTo(new StageAudience(3, 1));
    }

    @Test
    @DisplayName("#190: 체크인 판정처럼 대상·우선 값을 대소문자까지 정확히 비교해 센다")
    void comparesValuesExactlyLikeCheckIn() {
        vehicleRepository.save(new Vehicle(
                new VehicleExternalId("vehicle-" + UUID.randomUUID()),
                new VehicleSpec("model-a", "hw-1", "kr", "Ulsan")));
        CampaignTarget kr = new CampaignTarget("model-a", Set.of(), Set.of("KR"), Set.of());

        // 소문자 kr·Ulsan 차량은 대상 KR 에도, 우선 공장 ulsan 에도 들지 않는다
        assertThat(counter.count(kr, new FactoryPrioritySelector(Set.of("ulsan"))))
                .isEqualTo(new StageAudience(4, 2));
    }

    @Test
    @DisplayName("#277: 대상 조건이 비면 차종의 차량을 모두 센다")
    void countsAllVehiclesOfModelWithoutConditions() {
        assertThat(counter.countTargets(ALL_OF_MODEL_A)).isEqualTo(5);
    }

    @Test
    @DisplayName("#277: HW 버전·지역·생산 공장 조건마다 맞지 않는 차량을 뺀다")
    void filtersByEachCondition() {
        assertThat(counter.countTargets(new CampaignTarget("model-a", Set.of("hw-2"), Set.of(), Set.of())))
                .isEqualTo(1);
        assertThat(counter.countTargets(new CampaignTarget("model-a", Set.of(), Set.of("US"), Set.of())))
                .isEqualTo(1);
        assertThat(counter.countTargets(new CampaignTarget("model-a", Set.of(), Set.of(), Set.of("ulsan", "asan"))))
                .isEqualTo(4);
    }

    @Test
    @DisplayName("#277: 차량이 없는 차종은 0 을 센다")
    void countsZeroForModelWithoutVehicles() {
        assertThat(counter.countTargets(new CampaignTarget("model-z", Set.of(), Set.of(), Set.of())))
                .isZero();
    }

    @Test
    @DisplayName("#277: 등록 전 대상 수는 같은 조건으로 등록했을 때의 단계 대상 수와 같다")
    void matchesStageAudienceTotal() {
        CampaignTarget krHw1 = new CampaignTarget("model-a", Set.of("hw-1"), Set.of("KR"), Set.of());

        assertThat(counter.countTargets(krHw1))
                .isEqualTo(counter.count(krHw1, new RatioSelector()).totalCount());
    }
}
