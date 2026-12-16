package com.orbit.server.domain.update.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.ArtifactFixture;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.domain.campaign.domain.CampaignFixture;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.domain.shared.FailureReason;
import com.orbit.server.domain.update.domain.UpdateStatus;
import com.orbit.server.domain.update.dto.command.ReportUpdateResultCommand;
import com.orbit.server.domain.vehicle.domain.Vehicle;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import com.orbit.server.domain.vehicle.repository.VehicleRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 업데이트 결과 지표와 버린 결과 지표를 커밋된 것만 세는지 실제 커밋·롤백으로 확인한다. (#248, #276)
 *
 * <p>결과·실패 사유별 시계열은 {@link UpdateResultMetricsTest} 가 확인하므로 여기서는 전체 합의 차이만 본다. 지표는 컨텍스트를 함께 쓰는
 * 다른 테스트의 기록도 세므로 기록 전후의 차이로 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
// 커밋 뒤 동작을 확인하느라 트랜잭션 롤백에 기대지 않으므로 지운다. 결과·시도 이력은 FK 의 ON DELETE CASCADE 로 함께 지워진다
@Sql(
        statements = {"DELETE FROM vehicle", "DELETE FROM campaign", "DELETE FROM artifact"},
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class UpdateResultCountingTest {

    private static final Instant FINISHED_AT = Instant.parse("2026-10-01T12:00:00Z");

    @Autowired
    private UpdateResultService service;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private ArtifactRepository artifactRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private MeterRegistry registry;

    private Long vehicleId;
    private Long campaignId;

    @BeforeEach
    void setUp() {
        vehicleId = vehicleRepository
                .save(new Vehicle(
                        new VehicleExternalId("vehicle-001"), new VehicleSpec("model-a", "hw-1", "KR", "factory-1")))
                .getId();
        Long artifactId =
                artifactRepository.save(ArtifactFixture.of("model-a", "1.0.1")).getId();
        campaignId = campaignRepository
                .save(CampaignFixture.campaign(
                        artifactId, new CampaignPeriod(FINISHED_AT, FINISHED_AT.plus(Duration.ofDays(1)))))
                .getId();
    }

    @Test
    @DisplayName("결과 기록이 커밋되면 1 센다")
    void countsCommittedResult() {
        double before = totalCount();

        service.record(vehicleId, reportOf(campaignId, UpdateStatus.FAILED, FailureReason.DOWNLOAD_FAILED));

        assertThat(totalCount()).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("결과를 기록한 트랜잭션이 롤백되면 세지 않는다. 롤백된 결과는 차량이 다시 보내므로 두 번 세지 않기 위해서다")
    void doesNotCountRolledBackResult() {
        double before = totalCount();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            service.record(vehicleId, reportOf(campaignId, UpdateStatus.SUCCEEDED, null));
            status.setRollbackOnly();
        });

        assertThat(totalCount()).isEqualTo(before);
    }

    @Test
    @DisplayName("형식이 틀렸거나 캠페인이 없어 버린 보고는 세지 않는다")
    void doesNotCountDiscardedReports() {
        double before = totalCount();

        service.record(vehicleId, reportOf(campaignId, UpdateStatus.FAILED, null));
        service.record(vehicleId, reportOf(Long.MAX_VALUE, UpdateStatus.SUCCEEDED, null));

        assertThat(totalCount()).isEqualTo(before);
    }

    @Test
    @DisplayName("형식이 틀린 보고를 버리면 invalid_report 를 1 센다")
    void countsDroppedInvalidReport() {
        double before = droppedCount("invalid_report");

        service.record(vehicleId, reportOf(campaignId, UpdateStatus.FAILED, null));

        assertThat(droppedCount("invalid_report")).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("없는 캠페인의 보고를 버리면 campaign_not_found 를 1 센다")
    void countsDroppedReportOfMissingCampaign() {
        double before = droppedCount("campaign_not_found");

        service.record(vehicleId, reportOf(Long.MAX_VALUE, UpdateStatus.SUCCEEDED, null));

        assertThat(droppedCount("campaign_not_found")).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("보고를 버린 트랜잭션이 롤백되면 세지 않는다. 차량이 같은 보고를 다시 보내므로 두 번 세지 않기 위해서다")
    void doesNotCountDroppedReportOfRolledBackTransaction() {
        double before = droppedCount("campaign_not_found");

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            service.record(vehicleId, reportOf(Long.MAX_VALUE, UpdateStatus.SUCCEEDED, null));
            status.setRollbackOnly();
        });

        assertThat(droppedCount("campaign_not_found")).isEqualTo(before);
    }

    private static ReportUpdateResultCommand reportOf(Long campaignId, UpdateStatus result, FailureReason reason) {
        String reasonName = reason == null ? null : reason.name();
        return new ReportUpdateResultCommand(campaignId, result.name(), reasonName, null, FINISHED_AT.toString(), null);
    }

    private double droppedCount(String reason) {
        return registry.get(UpdateResultMetrics.DROPPED)
                .tag(UpdateResultMetrics.DROP_REASON_TAG, reason)
                .counter()
                .count();
    }

    private double totalCount() {
        return registry.get(UpdateResultMetrics.RESULTS).counters().stream()
                .mapToDouble(Counter::count)
                .sum();
    }
}
