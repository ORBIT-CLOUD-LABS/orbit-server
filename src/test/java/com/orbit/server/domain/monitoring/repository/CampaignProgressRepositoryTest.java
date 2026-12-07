package com.orbit.server.domain.monitoring.repository;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.monitoring.dto.projection.CampaignResultCount;
import com.orbit.server.domain.monitoring.dto.projection.ReportedVehicle;
import com.orbit.server.domain.monitoring.dto.projection.UnreportedVehicle;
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
class CampaignProgressRepositoryTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant END = Instant.parse("2026-11-01T00:00:00Z");
    private static final Instant FINISHED_AT = Instant.parse("2026-10-02T00:00:00Z");

    @Autowired
    private CampaignProgressRepository campaignProgressRepository;

    // monitoring 은 테이블만 읽으므로 다른 컨텍스트의 엔티티 대신 행을 바로 넣는다
    @Autowired
    private EntityManager em;

    private Long campaignId;
    private Long otherCampaignId;

    @BeforeEach
    void setUp() {
        campaignId = insertCampaign("1.0.1");
        otherCampaignId = insertCampaign("1.0.2");
    }

    @Test
    @DisplayName("캠페인 진행 현황: 결과가 없으면 집계 행이 없다")
    void countsNothingWithoutResults() {
        assertThat(campaignProgressRepository.findResultCounts(campaignId)).isEmpty();
    }

    @Test
    @DisplayName("캠페인 진행 현황: 이 캠페인의 결과만 결과·실패 사유별로 센다")
    void countsResultsOfCampaignByReason() {
        insertResult(insertVehicle("vehicle-001", "model-a"), campaignId, "SUCCEEDED", null);
        insertResult(insertVehicle("vehicle-002", "model-a"), campaignId, "SUCCEEDED", null);
        insertResult(insertVehicle("vehicle-003", "model-a"), campaignId, "FAILED", "HASH_MISMATCH");
        insertResult(insertVehicle("vehicle-004", "model-a"), campaignId, "FAILED", "INSTALL_FAILED");
        insertResult(insertVehicle("vehicle-005", "model-a"), otherCampaignId, "FAILED", "INSTALL_FAILED");

        // 0 인 실패 사유를 채우는 일은 CampaignResultCountsTest 가 본다
        assertThat(campaignProgressRepository.findResultCounts(campaignId))
                .containsExactlyInAnyOrder(
                        new CampaignResultCount("SUCCEEDED", null, 2),
                        new CampaignResultCount("FAILED", "HASH_MISMATCH", 1),
                        new CampaignResultCount("FAILED", "INSTALL_FAILED", 1));
    }

    @Test
    @DisplayName("캠페인 진행 현황: 같은 차종 중 이 캠페인에 결과를 보고하지 않은 차량만 후보로 고른다")
    void findsUnreportedVehiclesOfModel() {
        insertResult(insertVehicle("vehicle-001", "model-a"), campaignId, "SUCCEEDED", null);
        insertResult(insertVehicle("vehicle-002", "model-a"), otherCampaignId, "SUCCEEDED", null);
        insertVehicle("vehicle-003", "model-a");
        insertVehicle("vehicle-004", "model-b");

        assertThat(campaignProgressRepository.findUnreportedVehicles(campaignId, "model-a"))
                .containsExactlyInAnyOrder(
                        new UnreportedVehicle("vehicle-002", "model-a", "hw-1", "KR", "factory-1", "1.0.0"),
                        new UnreportedVehicle("vehicle-003", "model-a", "hw-1", "KR", "factory-1", "1.0.0"));
    }

    @Test
    @DisplayName("캠페인 진행 현황: 현재 상태가 없는 차량은 현재 버전을 몰라 후보에서 뺀다")
    void skipsVehicleWithoutState() {
        em.createNativeQuery("INSERT INTO vehicle (external_id, model, hw_version, region, factory)"
                        + " VALUES ('vehicle-001', 'model-a', 'hw-1', 'KR', 'factory-1')")
                .executeUpdate();

        assertThat(campaignProgressRepository.findUnreportedVehicles(campaignId, "model-a"))
                .isEmpty();
    }

    @Test
    @DisplayName("#192: 이 캠페인에 결과를 보고한 차량을 지금 차량 값과 결과로 조회한다")
    void findsReportedVehiclesOfCampaign() {
        insertResult(insertVehicle("vehicle-001", "model-a"), campaignId, "SUCCEEDED", null);
        insertResult(insertVehicle("vehicle-002", "model-a"), campaignId, "FAILED", "INSTALL_FAILED");
        insertResult(insertVehicle("vehicle-003", "model-a"), otherCampaignId, "SUCCEEDED", null);
        insertVehicle("vehicle-004", "model-a");

        assertThat(campaignProgressRepository.findReportedVehicles(campaignId))
                .containsExactlyInAnyOrder(
                        new ReportedVehicle("vehicle-001", "KR", "factory-1", "SUCCEEDED"),
                        new ReportedVehicle("vehicle-002", "KR", "factory-1", "FAILED"));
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
                .setParameter("startAt", START)
                .setParameter("endAt", END)
                .executeUpdate();
        return lastInsertId();
    }

    // 차량 등록과 같이 차량과 상태를 함께 만든다
    private Long insertVehicle(String externalId, String model) {
        em.createNativeQuery("INSERT INTO vehicle (external_id, model, hw_version, region, factory)"
                        + " VALUES (:externalId, :model, 'hw-1', 'KR', 'factory-1')")
                .setParameter("externalId", externalId)
                .setParameter("model", model)
                .executeUpdate();
        Long vehicleId = lastInsertId();
        em.createNativeQuery("INSERT INTO vehicle_state (vehicle_id, current_version) VALUES (:vehicleId, '1.0.0')")
                .setParameter("vehicleId", vehicleId)
                .executeUpdate();
        return vehicleId;
    }

    private void insertResult(Long vehicleId, Long campaignId, String result, String failureReason) {
        em.createNativeQuery("INSERT INTO update_result"
                        + " (vehicle_id, campaign_id, result, failure_reason, finished_at)"
                        + " VALUES (:vehicleId, :campaignId, :result, :failureReason, :finishedAt)")
                .setParameter("vehicleId", vehicleId)
                .setParameter("campaignId", campaignId)
                .setParameter("result", result)
                .setParameter("failureReason", failureReason)
                .setParameter("finishedAt", FINISHED_AT)
                .executeUpdate();
    }

    private Long lastInsertId() {
        return ((Number) em.createNativeQuery("SELECT LAST_INSERT_ID()").getSingleResult()).longValue();
    }
}
