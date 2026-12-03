package com.orbit.server.domain.update.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.update.domain.SoftwareVersion;
import com.orbit.server.domain.update.domain.VehicleLocation;
import com.orbit.server.domain.update.domain.VehicleState;
import com.orbit.server.domain.update.dto.projection.ManifestStateRow;
import com.orbit.server.domain.vehicle.domain.Vehicle;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import jakarta.persistence.EntityManager;
import java.time.Duration;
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
class VehicleStateLocationRecordTest {

    private static final VehicleLocation SEOUL = new VehicleLocation(37.5665, 126.978);
    private static final VehicleLocation BUSAN = new VehicleLocation(35.1796, 129.0756);

    @Autowired
    private VehicleStateRepository vehicleStateRepository;

    @Autowired
    private EntityManager em;

    private Long vehicleId;

    @BeforeEach
    void setUp() {
        Vehicle vehicle = new Vehicle(
                new VehicleExternalId("vehicle-001"), new VehicleSpec("model-a", "hw-1", "KR", "factory-1"));
        em.persist(vehicle);
        vehicleId = vehicle.getId();
        em.persist(new VehicleState(vehicleId, new SoftwareVersion("1.0.0")));
        em.flush();
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 차량 위치와 갱신 시각을 DB 시계로 기록한다")
    void recordsLocationWithDatabaseClock() {
        int updated = vehicleStateRepository.recordLocation(vehicleId, SEOUL);

        assertThat(updated).isEqualTo(1);
        ManifestStateRow row = manifestState();
        assertThat(locationOf(row)).isEqualTo(SEOUL);
        // 방금 DB 시계로 기록했으므로 같은 시계로 잰 경과 시간은 0 에 가깝다
        assertThat(row.locationAgeMicros()).isBetween(0L, Duration.ofSeconds(5).toNanos() / 1_000);
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 새 위치로 이전 위치를 덮어쓴다")
    void overwritesPreviousLocation() {
        vehicleStateRepository.recordLocation(vehicleId, SEOUL);

        vehicleStateRepository.recordLocation(vehicleId, BUSAN);

        assertThat(locationOf(manifestState())).isEqualTo(BUSAN);
    }

    @Test
    @DisplayName("위치를 받은 적 없으면 위도·경도·경과 시간이 모두 비어 있다")
    void readsNoLocationBeforeFirstReport() {
        ManifestStateRow row = manifestState();

        assertThat(row.currentVersion()).isEqualTo("1.0.0");
        assertThat(row.latitude()).isNull();
        assertThat(row.longitude()).isNull();
        assertThat(row.locationAgeMicros()).isNull();
    }

    @Test
    @DisplayName("상태가 없는 차량이면 아무것도 기록하지 않는다")
    void recordsNothingWithoutState() {
        assertThat(vehicleStateRepository.recordLocation(vehicleId + 1, SEOUL)).isZero();
    }

    private ManifestStateRow manifestState() {
        return vehicleStateRepository.findManifestStateById(vehicleId).orElseThrow();
    }

    private static VehicleLocation locationOf(ManifestStateRow row) {
        return new VehicleLocation(row.latitude().doubleValue(), row.longitude().doubleValue());
    }
}
