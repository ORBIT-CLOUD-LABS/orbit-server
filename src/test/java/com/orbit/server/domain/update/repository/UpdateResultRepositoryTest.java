package com.orbit.server.domain.update.repository;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.shared.FailureReason;
import com.orbit.server.domain.update.domain.UpdateFailure;
import com.orbit.server.domain.update.domain.UpdateOutcome;
import com.orbit.server.domain.update.domain.UpdateStatus;
import com.orbit.server.domain.vehicle.domain.Vehicle;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class UpdateResultRepositoryTest {

    private static final Instant FINISHED_AT = Instant.parse("2026-10-01T12:00:00Z");
    private static final UpdateOutcome SUCCEEDED = new UpdateOutcome(UpdateStatus.SUCCEEDED, null, FINISHED_AT, null);
    private static final UpdateOutcome FAILED = new UpdateOutcome(
            UpdateStatus.FAILED, new UpdateFailure(FailureReason.HASH_MISMATCH, "sha256 mismatch"), FINISHED_AT, null);

    @Autowired
    private UpdateResultRepository updateResultRepository;

    @Autowired
    private EntityManager em;

    private Long vehicleId;
    private Long campaignId;

    @BeforeEach
    void setUp() {
        Vehicle vehicle = new Vehicle(
                new VehicleExternalId("vehicle-001"), new VehicleSpec("model-a", "hw-1", "KR", "factory-1"));
        em.persist(vehicle);
        vehicleId = vehicle.getId();
        ArtifactRelease release = new ArtifactRelease("model-a", "1.0.1");
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        em.persist(artifact);
        CampaignCondition condition = new CampaignCondition(
                new CampaignTarget("model-a", null, null, null),
                VersionRange.unbounded(),
                new CampaignPeriod(FINISHED_AT, FINISHED_AT.plus(Duration.ofDays(1))));
        Campaign campaign = new Campaign(new CampaignName("campaign"), artifact.getId(), condition);
        em.persist(campaign);
        campaignId = campaign.getId();
    }

    @Test
    @DisplayName("UPDATE-REQ-001: 성공 결과를 실패 정보 없이 기록한다")
    void recordsSucceeded() {
        updateResultRepository.record(vehicleId, campaignId, SUCCEEDED);

        assertThat(results()).containsExactly("SUCCEEDED:null:null:2026-10-01 12:00:00");
    }

    @Test
    @DisplayName("UPDATE-REQ-001: 실패 결과를 실패 사유·상세와 함께 기록한다")
    void recordsFailed() {
        updateResultRepository.record(vehicleId, campaignId, FAILED);

        assertThat(results()).containsExactly("FAILED:HASH_MISMATCH:sha256 mismatch:2026-10-01 12:00:00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SIGNATURE_INVALID", "DOWNGRADE_REJECTED"})
    @DisplayName("UPDATE-REQ-001: 펌웨어 서명 검증 실패·다운그레이드 거부 결과를 기록한다")
    void recordsPhase2FailureReasons(String reason) {
        UpdateFailure failure = new UpdateFailure(FailureReason.valueOf(reason), null);

        updateResultRepository.record(
                vehicleId, campaignId, new UpdateOutcome(UpdateStatus.FAILED, failure, FINISHED_AT, null));

        assertThat(results()).containsExactly("FAILED:" + reason + ":null:2026-10-01 12:00:00");
    }

    @Test
    @DisplayName("UPDATE-REQ-001: 차량이 실제로 파일을 받은 Edge 를 함께 기록한다")
    void recordsDownloadEdge() {
        updateResultRepository.record(
                vehicleId, campaignId, new UpdateOutcome(UpdateStatus.SUCCEEDED, null, FINISHED_AT, "edge-seoul"));

        assertThat(downloadEdges()).containsExactly("edge-seoul");
    }

    @Test
    @DisplayName("UPDATE-POL-001: 다시 보고하면 받은 Edge 도 마지막 보고로 덮어쓴다")
    void overwritesDownloadEdge() {
        updateResultRepository.record(
                vehicleId, campaignId, new UpdateOutcome(UpdateStatus.SUCCEEDED, null, FINISHED_AT, "edge-seoul"));

        updateResultRepository.record(vehicleId, campaignId, SUCCEEDED);

        assertThat(downloadEdges()).containsExactly("null");
    }

    @Test
    @DisplayName("UPDATE-POL-001: 같은 차량·캠페인의 결과는 마지막 보고로 덮어쓴다")
    void overwritesWithLatestReport() {
        updateResultRepository.record(vehicleId, campaignId, FAILED);

        updateResultRepository.record(
                vehicleId,
                campaignId,
                new UpdateOutcome(UpdateStatus.SUCCEEDED, null, FINISHED_AT.plusSeconds(60), null));

        assertThat(results()).containsExactly("SUCCEEDED:null:null:2026-10-01 12:01:00");
    }

    @Test
    @DisplayName("UPDATE-POL-001: 같은 결과를 다시 보고해도 결과는 하나다")
    void recordsSameReportIdempotently() {
        updateResultRepository.record(vehicleId, campaignId, FAILED);

        updateResultRepository.record(vehicleId, campaignId, FAILED);

        assertThat(results()).containsExactly("FAILED:HASH_MISMATCH:sha256 mismatch:2026-10-01 12:00:00");
    }

    @SuppressWarnings("unchecked")
    private List<String> downloadEdges() {
        return em.createNativeQuery("SELECT IFNULL(edge_id, 'null') FROM update_result"
                        + " WHERE vehicle_id = :vehicleId AND campaign_id = :campaignId")
                .setParameter("vehicleId", vehicleId)
                .setParameter("campaignId", campaignId)
                .getResultList();
    }

    // 영속성 컨텍스트가 아닌 DB 에 실제로 기록된 결과를 확인한다. 세션 시간대는 UTC 로 고정돼 있다
    @SuppressWarnings("unchecked")
    private List<String> results() {
        return em.createNativeQuery("SELECT CONCAT_WS(':', result, IFNULL(failure_reason, 'null'),"
                        + " IFNULL(failure_detail, 'null'), DATE_FORMAT(finished_at, '%Y-%m-%d %H:%i:%s'))"
                        + " FROM update_result WHERE vehicle_id = :vehicleId AND campaign_id = :campaignId")
                .setParameter("vehicleId", vehicleId)
                .setParameter("campaignId", campaignId)
                .getResultList();
    }
}
