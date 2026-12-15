package com.orbit.server.domain.monitoring.repository;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static java.time.temporal.ChronoUnit.MINUTES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.monitoring.dto.projection.VehicleLastLocation;
import com.orbit.server.domain.monitoring.dto.projection.VehicleLastUpdate;
import com.orbit.server.domain.monitoring.dto.projection.VehicleStatus;
import com.orbit.server.domain.monitoring.dto.projection.VehicleStatusChanges;
import com.orbit.server.domain.monitoring.dto.projection.VehicleStatusSnapshot;
import jakarta.persistence.EntityManager;
import java.time.Instant;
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
class VehicleStatusViewRepositoryTest {

    private static final Instant EARLIER = Instant.parse("2026-10-01T12:00:00Z");
    private static final Instant LATER = Instant.parse("2026-10-01T12:05:00Z");

    @Autowired
    private VehicleStatusViewRepository vehicleStatusViewRepository;

    // monitoring 은 뷰로 테이블만 읽으므로 다른 컨텍스트의 엔티티 대신 행을 바로 넣어 보고 시각까지 정한다
    @Autowired
    private EntityManager em;

    private Long firstCampaignId;
    private Long secondCampaignId;

    @BeforeEach
    void setUp() {
        firstCampaignId = insertCampaign("1.0.1");
        secondCampaignId = insertCampaign("1.0.2");
    }

    @Test
    @DisplayName("MONITORING-REQ-004: 차량이 없으면 기준 시각과 빈 목록을 응답한다")
    void returnsEmptyVehiclesWithAsOf() {
        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.asOf()).isNotNull();
        assertThat(snapshot.vehicles()).isEmpty();
    }

    @Test
    @DisplayName("MONITORING-REQ-004: 업데이트 결과가 없는 차량은 결과 필드를 비워서 응답한다")
    void returnsVehicleWithoutUpdateResult() {
        Long vehicleId = insertVehicle("vehicle-001");
        checkIn(vehicleId);

        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.vehicles()).singleElement().satisfies(status -> {
            assertThat(status.vehicleId()).isEqualTo("vehicle-001");
            assertThat(status.model()).isEqualTo("model-a");
            assertThat(status.currentVersion()).isEqualTo("1.0.0");
            assertThat(status.lastSeenAt()).isEqualTo(EARLIER);
            assertThat(status.updatedAt()).isNotNull();
            assertThat(status.campaignId()).isNull();
            assertThat(status.lastResult()).isNull();
            assertThat(status.failureReason()).isNull();
        });
    }

    @Test
    @DisplayName("MONITORING-REQ-004: 체크인한 적 없는 차량은 마지막 체크인 시각을 비워서 응답한다")
    void returnsVehicleNeverCheckedIn() {
        insertVehicle("vehicle-001");

        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.vehicles())
                .singleElement()
                .extracting(VehicleStatus::lastSeenAt)
                .isNull();
    }

    @Test
    @DisplayName("MONITORING-POL-003: 실패한 업데이트는 캠페인과 실패 사유를 함께 응답한다")
    void returnsFailedUpdateResult() {
        Long vehicleId = insertVehicle("vehicle-001");
        insertFailed(vehicleId, firstCampaignId, EARLIER);

        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.vehicles()).singleElement().satisfies(status -> {
            assertThat(status.campaignId()).isEqualTo(firstCampaignId);
            assertThat(status.lastResult()).isEqualTo("FAILED");
            assertThat(status.failureReason()).isEqualTo("HASH_MISMATCH");
        });
    }

    @Test
    @DisplayName("MONITORING-POL-003: 업데이트 결과가 여러 개면 가장 늦게 보고된 결과를 응답한다")
    void returnsLatestReportedResult() {
        Long vehicleId = insertVehicle("vehicle-001");
        insertSucceeded(vehicleId, secondCampaignId, LATER);
        insertFailed(vehicleId, firstCampaignId, EARLIER);

        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.vehicles()).singleElement().satisfies(status -> {
            assertThat(status.campaignId()).isEqualTo(secondCampaignId);
            assertThat(status.lastResult()).isEqualTo("SUCCEEDED");
            assertThat(status.failureReason()).isNull();
        });
    }

    @Test
    @DisplayName("MONITORING-POL-003: 보고 시각이 같으면 나중에 기록한 결과를 응답한다")
    void returnsLastRecordedResultOnSameReportedAt() {
        Long vehicleId = insertVehicle("vehicle-001");
        insertFailed(vehicleId, firstCampaignId, EARLIER);
        insertSucceeded(vehicleId, secondCampaignId, EARLIER);

        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.vehicles())
                .singleElement()
                .extracting(VehicleStatus::campaignId)
                .isEqualTo(secondCampaignId);
    }

    @Test
    @DisplayName("MONITORING-REQ-004: 위치·배정 Edge·최근 결과의 다운로드 Edge 를 함께 응답한다")
    void returnsLocationAndEdges() {
        Long vehicleId = insertVehicle("vehicle-001");
        locate(vehicleId);
        insertSucceeded(vehicleId, firstCampaignId, EARLIER);
        insertFailedWithDetail(vehicleId, secondCampaignId, LATER);

        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.vehicles()).singleElement().satisfies(status -> {
            assertThat(status.location()).isEqualTo(new VehicleLastLocation(37.5665, 126.978, EARLIER));
            assertThat(status.assignedEdgeId()).isEqualTo("edge-seoul");
            assertThat(status.downloadedEdgeId()).isEqualTo("edge-daejeon");
        });
    }

    @Test
    @DisplayName("MONITORING-REQ-004: 위치를 받은 적 없고 Edge 가 없는 차량은 위치·배정 Edge·다운로드 Edge 를 비워서 응답한다")
    void returnsVehicleWithoutLocationAndEdges() {
        Long vehicleId = insertVehicle("vehicle-001");
        insertSucceeded(vehicleId, firstCampaignId, EARLIER);

        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.vehicles()).singleElement().satisfies(status -> {
            assertThat(status.location()).isNull();
            assertThat(status.assignedEdgeId()).isNull();
            assertThat(status.downloadedEdgeId()).isNull();
        });
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 변경분도 위치·배정 Edge·최근 결과의 다운로드 Edge 를 함께 응답한다")
    void returnsChangesWithLocationAndEdges() {
        Long vehicleId = insertVehicle("vehicle-001");
        locate(vehicleId);
        insertFailedWithDetail(vehicleId, firstCampaignId, EARLIER);
        changeStateAt(vehicleId, LATER);

        VehicleStatusChanges changes = vehicleStatusViewRepository.findChangesSince(EARLIER);

        assertThat(changes.vehicles()).singleElement().satisfies(status -> {
            assertThat(status.location()).isEqualTo(new VehicleLastLocation(37.5665, 126.978, EARLIER));
            assertThat(status.assignedEdgeId()).isEqualTo("edge-seoul");
            assertThat(status.downloadedEdgeId()).isEqualTo("edge-daejeon");
        });
    }

    @Test
    @DisplayName("MONITORING-REQ-004: 차량이 알려 준 업데이트 진행 단계와 받는 중인 캠페인을 응답한다")
    void returnsUpdateProgress() {
        Long vehicleId = insertVehicle("vehicle-001");
        reportProgress(vehicleId, "DOWNLOADING", firstCampaignId);

        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.vehicles()).singleElement().satisfies(status -> {
            assertThat(status.updateProgress()).isEqualTo("DOWNLOADING");
            assertThat(status.progressCampaignId()).isEqualTo(firstCampaignId);
        });
    }

    @Test
    @DisplayName("MONITORING-REQ-004: 진행 상태를 알 수 없는 차량은 진행 단계와 캠페인을 비워서 응답한다")
    void returnsVehicleWithoutUpdateProgress() {
        insertVehicle("vehicle-001");

        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.vehicles()).singleElement().satisfies(status -> {
            assertThat(status.updateProgress()).isNull();
            assertThat(status.progressCampaignId()).isNull();
        });
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 변경분도 업데이트 진행 단계와 받는 중인 캠페인을 응답한다")
    void returnsChangesWithUpdateProgress() {
        Long vehicleId = insertVehicle("vehicle-001");
        reportProgress(vehicleId, "INSTALLING", firstCampaignId);
        changeStateAt(vehicleId, LATER);

        VehicleStatusChanges changes = vehicleStatusViewRepository.findChangesSince(EARLIER);

        assertThat(changes.vehicles()).singleElement().satisfies(status -> {
            assertThat(status.updateProgress()).isEqualTo("INSTALLING");
            assertThat(status.progressCampaignId()).isEqualTo(firstCampaignId);
        });
    }

    @Test
    @DisplayName("MONITORING-REQ-004: 전체 차량을 vehicleId 오름차순으로 응답한다")
    void returnsAllVehiclesOrderedByVehicleId() {
        insertVehicle("vehicle-002");
        insertVehicle("vehicle-001");

        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.vehicles())
                .extracting(VehicleStatus::vehicleId)
                .containsExactly("vehicle-001", "vehicle-002");
    }

    @Test
    @DisplayName("MONITORING-POL-001: 기준 시각은 차량 상태를 읽기 전 DB 시각이라 상태 변경 시각보다 앞서지 않는다")
    void asOfIsNotBeforeUpdatedAt() {
        insertVehicle("vehicle-001");

        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.vehicles())
                .singleElement()
                .satisfies(status -> assertThat(snapshot.asOf()).isAfterOrEqualTo(status.updatedAt()));
    }

    @Test
    @DisplayName("MONITORING-POL-001: 기준 시각은 JVM 시간대와 상관없이 DB 시각과 같은 순간이다")
    void asOfIsSameInstantAsDbTime() {
        insertVehicle("vehicle-001");

        VehicleStatusSnapshot snapshot = vehicleStatusViewRepository.findSnapshot();

        assertThat(snapshot.vehicles())
                .singleElement()
                .satisfies(status -> assertThat(snapshot.asOf()).isCloseTo(status.updatedAt(), within(1, MINUTES)));
    }

    @Test
    @DisplayName("MONITORING-POL-001: 변경분의 기준 시각은 JVM 시간대와 상관없이 DB 시각과 같은 순간이다")
    void changesAsOfIsSameInstantAsDbTime() {
        insertVehicle("vehicle-001");

        VehicleStatusChanges changes = vehicleStatusViewRepository.findChangesSince(EARLIER);

        assertThat(changes.vehicles())
                .singleElement()
                .satisfies(status -> assertThat(changes.asOf()).isCloseTo(status.updatedAt(), within(1, MINUTES)));
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 주어진 시각보다 늦게 바뀐 차량만 변경분으로 응답한다")
    void returnsVehiclesUpdatedAfterSince() {
        changeStateAt(insertVehicle("vehicle-001"), EARLIER);
        changeStateAt(insertVehicle("vehicle-002"), LATER);

        VehicleStatusChanges changes = vehicleStatusViewRepository.findChangesSince(EARLIER);

        assertThat(changes.vehicles()).extracting(VehicleStatus::vehicleId).containsExactly("vehicle-002");
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 주어진 시각과 같은 시각에 바뀐 차량은 변경분에 넣지 않는다")
    void excludesVehicleUpdatedAtSince() {
        changeStateAt(insertVehicle("vehicle-001"), LATER);

        VehicleStatusChanges changes = vehicleStatusViewRepository.findChangesSince(LATER);

        assertThat(changes.vehicles()).isEmpty();
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 바뀐 차량이 없으면 기준 시각과 빈 목록을 응답한다")
    void returnsEmptyChangesWithAsOf() {
        changeStateAt(insertVehicle("vehicle-001"), EARLIER);

        VehicleStatusChanges changes = vehicleStatusViewRepository.findChangesSince(LATER);

        assertThat(changes.asOf()).isNotNull();
        assertThat(changes.vehicles()).isEmpty();
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 변경분은 스냅샷과 같은 형식으로 vehicleId 오름차순으로 응답한다")
    void returnsChangesInSnapshotFormatOrderedByVehicleId() {
        Long secondVehicleId = insertVehicle("vehicle-002");
        insertFailed(secondVehicleId, firstCampaignId, EARLIER);
        changeStateAt(secondVehicleId, LATER);
        changeStateAt(insertVehicle("vehicle-001"), LATER);

        VehicleStatusChanges changes = vehicleStatusViewRepository.findChangesSince(EARLIER);

        assertThat(changes.vehicles())
                .extracting(VehicleStatus::vehicleId, VehicleStatus::updatedAt, VehicleStatus::lastResult)
                .containsExactly(tuple("vehicle-001", LATER, null), tuple("vehicle-002", LATER, "FAILED"));
    }

    @Test
    @DisplayName("MONITORING-POL-001: 변경분의 기준 시각은 차량 상태를 읽기 전 DB 시각이라 상태 변경 시각보다 앞서지 않는다")
    void changesAsOfIsNotBeforeUpdatedAt() {
        insertVehicle("vehicle-001");

        VehicleStatusChanges changes = vehicleStatusViewRepository.findChangesSince(EARLIER);

        assertThat(changes.vehicles())
                .singleElement()
                .satisfies(status -> assertThat(changes.asOf()).isAfterOrEqualTo(status.updatedAt()));
    }

    // 차량 상세는 보조 API(제안)라 요구사항 ID 가 없다
    @Test
    @DisplayName("차량 상세: 차량 정보·현재 상태·위치·배정 Edge·최근 업데이트 결과·업데이트 진행 상태를 함께 조회한다")
    void findsDetailWithLocationAndLastUpdate() {
        Long vehicleId = insertVehicle("vehicle-001");
        checkIn(vehicleId);
        locate(vehicleId);
        insertSucceeded(vehicleId, firstCampaignId, EARLIER);
        insertFailedWithDetail(vehicleId, secondCampaignId, LATER);
        reportProgress(vehicleId, "DOWNLOADING", firstCampaignId);

        assertThat(vehicleStatusViewRepository.findDetail("vehicle-001")).hasValueSatisfying(detail -> {
            assertThat(detail.vehicleId()).isEqualTo("vehicle-001");
            assertThat(detail.model()).isEqualTo("model-a");
            assertThat(detail.hwVersion()).isEqualTo("hw-1");
            assertThat(detail.region()).isEqualTo("KR");
            assertThat(detail.factory()).isEqualTo("factory-1");
            assertThat(detail.currentVersion()).isEqualTo("1.0.0");
            assertThat(detail.lastSeenAt()).isEqualTo(EARLIER);
            assertThat(detail.updatedAt()).isNotNull();
            assertThat(detail.location()).isEqualTo(new VehicleLastLocation(37.5665, 126.978, EARLIER));
            assertThat(detail.assignedEdgeId()).isEqualTo("edge-seoul");
            assertThat(detail.lastUpdate())
                    .isEqualTo(new VehicleLastUpdate(
                            secondCampaignId,
                            "FAILED",
                            "SIGNATURE_INVALID",
                            "unknown keyId: v2",
                            "edge-daejeon",
                            LATER));
            assertThat(detail.updateProgress()).isEqualTo("DOWNLOADING");
            assertThat(detail.progressCampaignId()).isEqualTo(firstCampaignId);
        });
    }

    @Test
    @DisplayName("차량 상세: 위치를 받은 적 없고 업데이트 결과·진행 상태가 없으면 위치·배정 Edge·최근 결과·진행 상태를 비운다")
    void findsDetailWithoutLocationAndLastUpdate() {
        insertVehicle("vehicle-001");

        assertThat(vehicleStatusViewRepository.findDetail("vehicle-001")).hasValueSatisfying(detail -> {
            assertThat(detail.vehicleId()).isEqualTo("vehicle-001");
            assertThat(detail.lastSeenAt()).isNull();
            assertThat(detail.location()).isNull();
            assertThat(detail.assignedEdgeId()).isNull();
            assertThat(detail.lastUpdate()).isNull();
            assertThat(detail.updateProgress()).isNull();
            assertThat(detail.progressCampaignId()).isNull();
        });
    }

    @Test
    @DisplayName("차량 상세: 차량이 없으면 빈 값을 돌려준다")
    void findsNoDetailForUnknownVehicle() {
        insertVehicle("vehicle-001");

        assertThat(vehicleStatusViewRepository.findDetail("vehicle-999")).isEmpty();
    }

    private Long insertCampaign(String version) {
        em.createNativeQuery("INSERT INTO artifact (model, version, sha256, size_bytes, path, signature, key_id)"
                        + " VALUES ('model-a', :version, :sha256, 1, :path, :signature, :keyId)")
                .setParameter("version", version)
                .setParameter("sha256", "a".repeat(64))
                .setParameter("path", "/firmware/model-a/" + version)
                .setParameter("signature", SIGNATURE.signature())
                .setParameter("keyId", SIGNATURE.keyId())
                .executeUpdate();
        em.createNativeQuery("INSERT INTO campaign (artifact_id, name, model, start_at, end_at, status)"
                        + " VALUES (LAST_INSERT_ID(), 'campaign', 'model-a', :startAt, :endAt, 'ACTIVE')")
                .setParameter("startAt", EARLIER)
                .setParameter("endAt", LATER)
                .executeUpdate();
        return lastInsertId();
    }

    // 차량 등록과 같이 차량과 상태를 함께 만든다
    private Long insertVehicle(String externalId) {
        em.createNativeQuery("INSERT INTO vehicle (external_id, model, hw_version, region, factory)"
                        + " VALUES (:externalId, 'model-a', 'hw-1', 'KR', 'factory-1')")
                .setParameter("externalId", externalId)
                .executeUpdate();
        Long vehicleId = lastInsertId();
        em.createNativeQuery("INSERT INTO vehicle_state (vehicle_id, current_version) VALUES (:vehicleId, '1.0.0')")
                .setParameter("vehicleId", vehicleId)
                .executeUpdate();
        return vehicleId;
    }

    private void checkIn(Long vehicleId) {
        em.createNativeQuery("UPDATE vehicle_state SET last_seen_at = :lastSeenAt WHERE vehicle_id = :vehicleId")
                .setParameter("lastSeenAt", EARLIER)
                .setParameter("vehicleId", vehicleId)
                .executeUpdate();
    }

    // updated_at 을 직접 넣으면 ON UPDATE 로 덮이지 않으므로 변경 시각을 정할 수 있다
    private void changeStateAt(Long vehicleId, Instant updatedAt) {
        em.createNativeQuery("UPDATE vehicle_state SET updated_at = :updatedAt WHERE vehicle_id = :vehicleId")
                .setParameter("updatedAt", updatedAt)
                .setParameter("vehicleId", vehicleId)
                .executeUpdate();
    }

    private void insertSucceeded(Long vehicleId, Long campaignId, Instant reportedAt) {
        em.createNativeQuery("INSERT INTO update_result (vehicle_id, campaign_id, result, finished_at, reported_at)"
                        + " VALUES (:vehicleId, :campaignId, 'SUCCEEDED', :reportedAt, :reportedAt)")
                .setParameter("vehicleId", vehicleId)
                .setParameter("campaignId", campaignId)
                .setParameter("reportedAt", reportedAt)
                .executeUpdate();
    }

    private void insertFailed(Long vehicleId, Long campaignId, Instant reportedAt) {
        em.createNativeQuery("INSERT INTO update_result"
                        + " (vehicle_id, campaign_id, result, failure_reason, finished_at, reported_at)"
                        + " VALUES (:vehicleId, :campaignId, 'FAILED', 'HASH_MISMATCH', :reportedAt, :reportedAt)")
                .setParameter("vehicleId", vehicleId)
                .setParameter("campaignId", campaignId)
                .setParameter("reportedAt", reportedAt)
                .executeUpdate();
    }

    private void reportProgress(Long vehicleId, String stage, Long campaignId) {
        em.createNativeQuery("UPDATE vehicle_state SET update_progress = :stage, progress_campaign_id = :campaignId"
                        + " WHERE vehicle_id = :vehicleId")
                .setParameter("stage", stage)
                .setParameter("campaignId", campaignId)
                .setParameter("vehicleId", vehicleId)
                .executeUpdate();
    }

    private void locate(Long vehicleId) {
        em.createNativeQuery("UPDATE vehicle_state SET latitude = 37.5665, longitude = 126.978,"
                        + " location_updated_at = :locatedAt, assigned_edge_id = 'edge-seoul'"
                        + " WHERE vehicle_id = :vehicleId")
                .setParameter("locatedAt", EARLIER)
                .setParameter("vehicleId", vehicleId)
                .executeUpdate();
    }

    private void insertFailedWithDetail(Long vehicleId, Long campaignId, Instant reportedAt) {
        em.createNativeQuery("INSERT INTO update_result (vehicle_id, campaign_id, result, failure_reason,"
                        + " failure_detail, edge_id, finished_at, reported_at)"
                        + " VALUES (:vehicleId, :campaignId, 'FAILED', 'SIGNATURE_INVALID',"
                        + " 'unknown keyId: v2', 'edge-daejeon', :reportedAt, :reportedAt)")
                .setParameter("vehicleId", vehicleId)
                .setParameter("campaignId", campaignId)
                .setParameter("reportedAt", reportedAt)
                .executeUpdate();
    }

    private Long lastInsertId() {
        return ((Number) em.createNativeQuery("SELECT LAST_INSERT_ID()").getSingleResult()).longValue();
    }
}
