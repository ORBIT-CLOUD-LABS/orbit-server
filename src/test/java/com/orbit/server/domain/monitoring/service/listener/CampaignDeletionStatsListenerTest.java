package com.orbit.server.domain.monitoring.service.listener;

import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.ArtifactFixture;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignFixture;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.domain.campaign.service.CampaignDeletionService;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import com.orbit.server.domain.vehicle.dto.command.RegisterVehicleCommand;
import com.orbit.server.domain.vehicle.service.VehicleRegistrationService;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

/**
 * 캠페인 삭제 로그의 진행 중 차량 수를 실제 커밋한 데이터로 확인한다. 진행 중 차량 수는 별도 트랜잭션에서 세므로 테스트 트랜잭션의 커밋하지
 * 않은 데이터를 보지 못한다. (#274)
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
@Sql(
        statements = {"DELETE FROM vehicle", "DELETE FROM campaign", "DELETE FROM artifact"},
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class CampaignDeletionStatsListenerTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final CampaignPeriod PERIOD = new CampaignPeriod(START, START.plus(Duration.ofDays(365)));

    @Autowired
    private CampaignDeletionService campaignDeletionService;

    @Autowired
    private VehicleRegistrationService vehicleRegistrationService;

    @Autowired
    private ArtifactRepository artifactRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Test
    @DisplayName("#274: 결과를 보고하지 않았고 아직 목표 버전이 아닌 대상 차량을 진행 중으로 세어 삭제 로그에 남긴다")
    void logsInProgressVehiclesOnDelete(CapturedOutput output) {
        Long campaignId = saveInactiveCampaign();
        register("vehicle-001", "1.0.0");
        register("vehicle-002", "1.0.0");
        // 이미 목표 버전이라 진행 중이 아니다
        register("vehicle-003", "1.0.1");

        campaignDeletionService.delete(campaignId);

        assertThat(output.getOut())
                .contains("캠페인과 함께 결과를 지웁니다: campaignId=" + campaignId + ", 성공=0, 실패=0, 결과 미보고 진행 중 차량=2");
        assertThat(campaignRepository.findById(campaignId)).isEmpty();
    }

    private Long saveInactiveCampaign() {
        Long artifactId =
                artifactRepository.save(ArtifactFixture.of("model-a", "1.0.1")).getId();
        Campaign campaign = CampaignFixture.campaign(artifactId, PERIOD);
        campaign.changeStatus(CampaignStatus.INACTIVE, START);
        return campaignRepository.save(campaign).getId();
    }

    private void register(String vehicleId, String currentVersion) {
        vehicleRegistrationService.register(new RegisterVehicleCommand(
                new VehicleExternalId(vehicleId),
                new VehicleSpec("model-a", "hw-1", "KR", "factory-1"),
                currentVersion));
    }
}
