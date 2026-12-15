package com.orbit.server.domain.update.service;

import static com.orbit.server.domain.update.dto.command.ReportProgressCommand.NOT_REPORTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.update.domain.SoftwareVersion;
import com.orbit.server.domain.update.domain.VehicleLocation;
import com.orbit.server.domain.update.dto.result.ManifestVehicleState;
import com.orbit.server.domain.update.dto.result.ManifestVehicleState.LastLocation;
import com.orbit.server.domain.vehicle.domain.Vehicle;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import com.orbit.server.domain.vehicle.repository.VehicleRepository;
import com.orbit.server.global.error.InvalidValueException;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.util.List;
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
class VehicleStateServiceTest {

    private static final VehicleLocation SEOUL = new VehicleLocation(37.5665, 126.978);

    @Autowired
    private VehicleStateService vehicleStateService;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private EntityManager entityManager;

    private Long vehicleId;

    @BeforeEach
    void setUp() {
        Vehicle vehicle = new Vehicle(
                new VehicleExternalId("vehicle-001"), new VehicleSpec("model-a", "hw-1", "KR", "factory-1"));
        vehicleId = vehicleRepository.save(vehicle).getId();
    }

    @Test
    @DisplayName("VEHICLE-REQ-002: 처음 등록한 차량이면 현재 버전으로 상태를 만든다")
    void createsStateForNewVehicle() {
        vehicleStateService.recordCurrentVersion(vehicleId, "1.0.0");

        assertThat(currentVersions()).containsExactly("1.0.0");
    }

    @Test
    @DisplayName("VEHICLE-REQ-002: 재등록한 차량이면 현재 버전을 덮어쓴다")
    void overwritesVersionForReregisteredVehicle() {
        vehicleStateService.recordCurrentVersion(vehicleId, "1.0.0");

        vehicleStateService.recordCurrentVersion(vehicleId, "1.0.1");

        assertThat(currentVersions()).containsExactly("1.0.1");
    }

    @Test
    @DisplayName("VEHICLE-REQ-002: 재등록은 그 사이 기록된 체크인의 마지막 체크인 시각을 이전 값으로 되돌리지 않는다")
    void reregistrationKeepsLastSeenAtRecordedByCheckIn() {
        // 상태 엔티티가 마지막 체크인 시각 없이 영속성 컨텍스트에 남은 채 체크인이 native UPDATE 로 시각을 기록한다.
        // 재등록이 상태를 읽은 뒤 다른 트랜잭션의 체크인이 커밋된 경우와 같다
        vehicleStateService.recordCurrentVersion(vehicleId, "1.0.0");
        vehicleStateService.recordCheckIn(vehicleId, "1.0.0", NOT_REPORTED);
        Object checkedInAt = lastSeenAt();

        vehicleStateService.recordCurrentVersion(vehicleId, "1.0.1");

        assertThat(currentVersions()).containsExactly("1.0.1");
        assertThat(lastSeenAt()).isNotNull().isEqualTo(checkedInAt);
    }

    @Test
    @DisplayName("VEHICLE-REQ-002: 현재 버전이 비어 있으면 거부한다")
    void rejectsBlankVersion() {
        assertThatThrownBy(() -> vehicleStateService.recordCurrentVersion(vehicleId, " "))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 체크인하면 현재 버전과 마지막 체크인 시각을 덮어쓴다")
    void recordsCheckIn() {
        vehicleStateService.recordCurrentVersion(vehicleId, "1.0.0");

        vehicleStateService.recordCheckIn(vehicleId, "1.0.1", NOT_REPORTED);

        assertThat(currentVersions()).containsExactly("1.0.1");
        assertThat(lastSeenRecorded()).isTrue();
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 상태가 없는 차량의 체크인은 데이터가 어긋난 것이므로 서버 오류다")
    void failsCheckInWithoutState() {
        assertThatThrownBy(() -> vehicleStateService.recordCheckIn(vehicleId, "1.0.0", NOT_REPORTED))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 체크인한 현재 버전이 비어 있으면 거부한다")
    void rejectsBlankCheckInVersion() {
        vehicleStateService.recordCurrentVersion(vehicleId, "1.0.0");

        assertThatThrownBy(() -> vehicleStateService.recordCheckIn(vehicleId, " ", NOT_REPORTED))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 매니페스트용 상태로 마지막 체크인 때 기록한 현재 버전을 조회한다")
    void getsCurrentVersionRecordedAtLastCheckIn() {
        vehicleStateService.recordCurrentVersion(vehicleId, "1.0.0");
        vehicleStateService.recordCheckIn(vehicleId, "1.0.1", NOT_REPORTED);

        ManifestVehicleState state = vehicleStateService.getManifestState(vehicleId);

        assertThat(state.vehicleId()).isEqualTo(vehicleId);
        assertThat(state.currentVersion()).isEqualTo(new SoftwareVersion("1.0.1"));
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 상태가 없는 차량의 매니페스트용 상태 조회는 데이터가 어긋난 것이므로 서버 오류다")
    void failsGettingManifestStateWithoutState() {
        assertThatThrownBy(() -> vehicleStateService.getManifestState(vehicleId))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 위치를 받은 적이 없으면 마지막 위치가 비어 있다")
    void hasNoLastLocationBeforeFirstReport() {
        vehicleStateService.recordCurrentVersion(vehicleId, "1.0.0");

        assertThat(vehicleStateService.getManifestState(vehicleId).lastLocation())
                .isEmpty();
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 마지막 위치와 받은 뒤 지난 시간을 DB 시계로 잰다")
    void getsLastLocationWithAgeOnDatabaseClock() {
        vehicleStateService.recordCurrentVersion(vehicleId, "1.0.0");
        vehicleStateService.recordLocation(vehicleId, SEOUL);
        moveLocationUpdatedAtBack(Duration.ofMinutes(45));

        LastLocation last =
                vehicleStateService.getManifestState(vehicleId).lastLocation().orElseThrow();

        assertThat(last.location()).isEqualTo(SEOUL);
        assertThat(last.age()).isBetween(Duration.ofMinutes(45), Duration.ofMinutes(46));
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 매니페스트가 고른 Edge 를 기록하고 새 Edge 로 덮어쓴다")
    void assignsEdge() {
        vehicleStateService.recordCurrentVersion(vehicleId, "1.0.0");

        vehicleStateService.assignEdge(vehicleId, "edge-seoul");
        assertThat(assignedEdgeId()).isEqualTo("edge-seoul");

        vehicleStateService.assignEdge(vehicleId, "edge-busan");
        assertThat(assignedEdgeId()).isEqualTo("edge-busan");
    }

    @Test
    @DisplayName("Edge 배정은 그 사이 기록된 체크인의 현재 버전을 이전 값으로 되돌리지 않는다")
    void assigningEdgeKeepsVersionRecordedByCheckIn() {
        // 상태 엔티티가 1.0.0 으로 영속성 컨텍스트에 남은 채 체크인이 native UPDATE 로 1.0.1 을 기록한다
        vehicleStateService.recordCurrentVersion(vehicleId, "1.0.0");
        vehicleStateService.recordCheckIn(vehicleId, "1.0.1", NOT_REPORTED);

        vehicleStateService.assignEdge(vehicleId, "edge-seoul");

        assertThat(currentVersions()).containsExactly("1.0.1");
        assertThat(assignedEdgeId()).isEqualTo("edge-seoul");
    }

    @Test
    @DisplayName("상태가 없는 차량에 Edge 를 배정하면 데이터가 어긋난 것이므로 서버 오류다")
    void failsAssigningEdgeWithoutState() {
        assertThatThrownBy(() -> vehicleStateService.assignEdge(vehicleId, "edge-seoul"))
                .isInstanceOf(IllegalStateException.class);
    }

    private void moveLocationUpdatedAtBack(Duration duration) {
        entityManager
                .createNativeQuery(
                        "UPDATE vehicle_state SET location_updated_at = location_updated_at - INTERVAL :seconds"
                                + " SECOND WHERE vehicle_id = :vehicleId")
                .setParameter("seconds", duration.toSeconds())
                .setParameter("vehicleId", vehicleId)
                .executeUpdate();
    }

    private String assignedEdgeId() {
        entityManager.flush();
        return (String) entityManager
                .createNativeQuery("SELECT assigned_edge_id FROM vehicle_state WHERE vehicle_id = :vehicleId")
                .setParameter("vehicleId", vehicleId)
                .getSingleResult();
    }

    private boolean lastSeenRecorded() {
        Object recorded = entityManager
                .createNativeQuery("SELECT last_seen_at IS NOT NULL FROM vehicle_state WHERE vehicle_id = :vehicleId")
                .setParameter("vehicleId", vehicleId)
                .getSingleResult();
        return ((Number) recorded).intValue() == 1;
    }

    // 영속성 컨텍스트에 남은 변경을 먼저 반영해 DB 에 실제로 저장된 시각을 확인한다
    private Object lastSeenAt() {
        entityManager.flush();
        return entityManager
                .createNativeQuery("SELECT last_seen_at FROM vehicle_state WHERE vehicle_id = :vehicleId")
                .setParameter("vehicleId", vehicleId)
                .getSingleResult();
    }

    // 영속성 컨텍스트가 아닌 DB 에 실제로 저장된 버전을 확인한다
    @SuppressWarnings("unchecked")
    private List<String> currentVersions() {
        entityManager.flush();
        return entityManager
                .createNativeQuery("SELECT current_version FROM vehicle_state WHERE vehicle_id = :vehicleId")
                .setParameter("vehicleId", vehicleId)
                .getResultList();
    }
}
