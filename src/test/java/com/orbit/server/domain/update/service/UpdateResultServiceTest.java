package com.orbit.server.domain.update.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFixture;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignFixture;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.shared.FailureReason;
import com.orbit.server.domain.update.domain.UpdateStatus;
import com.orbit.server.domain.update.dto.command.ReportUpdateResultCommand;
import com.orbit.server.domain.vehicle.domain.Vehicle;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import com.orbit.server.global.logging.LogKeyValueCaptor;
import com.orbit.server.global.logging.LogKeys;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class UpdateResultServiceTest {

    private static final Instant FINISHED_AT = Instant.parse("2026-10-01T12:00:00Z");

    @Autowired
    private UpdateResultService service;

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
        Artifact artifact = ArtifactFixture.of("model-a", "1.0.1");
        em.persist(artifact);
        Campaign campaign = CampaignFixture.campaign(
                artifact.getId(), new CampaignPeriod(FINISHED_AT, FINISHED_AT.plus(Duration.ofDays(1))));
        em.persist(campaign);
        campaignId = campaign.getId();
    }

    @Test
    @DisplayName("UPDATE-REQ-001: 성공 보고를 기록한다")
    void recordsSucceeded() {
        service.record(vehicleId, reportOf(campaignId, UpdateStatus.SUCCEEDED, null));

        assertThat(results()).containsExactly("SUCCEEDED:null");
    }

    @Test
    @DisplayName("UPDATE-REQ-001: 실패 보고를 실패 사유와 함께 기록한다")
    void recordsFailed() {
        service.record(vehicleId, reportOf(campaignId, UpdateStatus.FAILED, FailureReason.INSTALL_FAILED));

        assertThat(results()).containsExactly("FAILED:INSTALL_FAILED");
    }

    @Test
    @DisplayName("UPDATE-POL-001: 같은 보고가 다시 와도 결과는 하나다")
    void recordsDuplicateReportOnce() {
        ReportUpdateResultCommand report = reportOf(campaignId, UpdateStatus.FAILED, FailureReason.HASH_MISMATCH);

        service.record(vehicleId, report);
        service.record(vehicleId, report);

        assertThat(results()).containsExactly("FAILED:HASH_MISMATCH");
    }

    // 일시 중지 전에 발급한 다운로드 URL 로 진행한 업데이트의 결과도 집계해야 한다 (#188)
    @Test
    @DisplayName("UPDATE-REQ-001: 일시 중지한 캠페인의 결과도 기록한다")
    void recordsResultOfPausedCampaign() {
        em.find(Campaign.class, campaignId).changeStatus(CampaignStatus.PAUSED, FINISHED_AT);
        em.flush();

        service.record(vehicleId, reportOf(campaignId, UpdateStatus.SUCCEEDED, null));

        assertThat(results()).containsExactly("SUCCEEDED:null");
    }

    @Test
    @DisplayName("UPDATE-REQ-001: 없는 캠페인의 결과는 차량이 체크인을 계속할 수 있도록 오류 없이 버린다")
    void discardsResultOfMissingCampaign() {
        service.record(vehicleId, reportOf(Long.MAX_VALUE, UpdateStatus.SUCCEEDED, null));

        assertThat(allResults()).isEmpty();
    }

    @Test
    @DisplayName("UPDATE-POL-001: 실패 보고에 실패 사유가 없으면 차량이 체크인을 계속할 수 있도록 오류 없이 버린다")
    void discardsFailedWithoutReason() {
        service.record(vehicleId, reportOf(campaignId, UpdateStatus.FAILED, null));

        assertThat(allResults()).isEmpty();
    }

    @Test
    @DisplayName("UPDATE-POL-001: 성공 보고에 실패 사유가 있으면 오류 없이 버린다")
    void discardsSucceededWithReason() {
        service.record(vehicleId, reportOf(campaignId, UpdateStatus.SUCCEEDED, FailureReason.DOWNLOAD_FAILED));

        assertThat(allResults()).isEmpty();
    }

    @Test
    @DisplayName("UPDATE-POL-001: 성공 보고에 실패 상세가 있으면 조용히 저장하지 않고 오류 없이 버린다")
    void discardsSucceededWithDetail() {
        service.record(
                vehicleId,
                new ReportUpdateResultCommand(campaignId, "SUCCEEDED", null, "detail", FINISHED_AT.toString(), null));

        assertThat(allResults()).isEmpty();
    }

    // 지표는 컨텍스트를 함께 쓰는 다른 테스트의 기록도 세므로, 기록 전후의 차이로 확인한다.
    // 테스트 트랜잭션은 롤백되어 커밋 후 콜백이 불리지 않으므로, 커밋은 등록된 콜백을 직접 불러 흉내 낸다
    @Nested
    @DisplayName("업데이트 결과 지표")
    class Metrics {

        @Autowired
        private MeterRegistry registry;

        @Test
        @DisplayName("성공을 기록하고 커밋하면 succeeded·none 시계열만 1 늘어난다")
        void countsSucceeded() {
            double succeededBefore = count("succeeded", "none");
            double totalBefore = totalCount();

            service.record(vehicleId, reportOf(campaignId, UpdateStatus.SUCCEEDED, null));
            commit();

            assertThat(count("succeeded", "none")).isEqualTo(succeededBefore + 1);
            assertThat(totalCount()).isEqualTo(totalBefore + 1);
        }

        @Test
        @DisplayName("실패를 기록하고 커밋하면 그 실패 사유의 시계열만 1 늘어난다")
        void countsFailedByReason() {
            double failedBefore = count("failed", "download_failed");
            double totalBefore = totalCount();

            service.record(vehicleId, reportOf(campaignId, UpdateStatus.FAILED, FailureReason.DOWNLOAD_FAILED));
            commit();

            assertThat(count("failed", "download_failed")).isEqualTo(failedBefore + 1);
            assertThat(totalCount()).isEqualTo(totalBefore + 1);
        }

        @Test
        @DisplayName("커밋 전에는 세지 않는다. 롤백된 결과는 차량이 다시 보내므로 두 번 세지 않기 위해서다")
        void doesNotCountBeforeCommit() {
            double totalBefore = totalCount();

            service.record(vehicleId, reportOf(campaignId, UpdateStatus.SUCCEEDED, null));

            assertThat(totalCount()).isEqualTo(totalBefore);
        }

        @Test
        @DisplayName("형식이 틀렸거나 캠페인이 없어 버린 보고는 세지 않는다")
        void doesNotCountDiscardedReports() {
            double totalBefore = totalCount();

            service.record(vehicleId, reportOf(campaignId, UpdateStatus.FAILED, null));
            service.record(vehicleId, reportOf(Long.MAX_VALUE, UpdateStatus.SUCCEEDED, null));
            commit();

            assertThat(totalCount()).isEqualTo(totalBefore);
        }

        private void commit() {
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        }

        private double count(String result, String failureReason) {
            return registry.get(UpdateResultMetrics.RESULTS)
                    .tag(UpdateResultMetrics.RESULT_TAG, result)
                    .tag(UpdateResultMetrics.FAILURE_REASON_TAG, failureReason)
                    .counter()
                    .count();
        }

        private double totalCount() {
            return registry.get(UpdateResultMetrics.RESULTS).counters().stream()
                    .mapToDouble(Counter::count)
                    .sum();
        }
    }

    @ParameterizedTest
    @CsvSource({
        "RAW-VEHICLE-INPUT, , 2026-10-01T12:00:00Z, 업데이트 결과",
        "FAILED, RAW-VEHICLE-INPUT, 2026-10-01T12:00:00Z, 실패 사유",
        "SUCCEEDED, , RAW-VEHICLE-INPUT, 업데이트 완료 시각"
    })
    @DisplayName("형식이 틀린 보고를 버릴 때 차량이 보낸 원문은 로그에 남기지 않고 틀린 항목만 남긴다")
    void logsRejectedFieldWithoutRawValue(
            String result, String failureReason, String finishedAt, String field, CapturedOutput output) {
        service.record(
                vehicleId, new ReportUpdateResultCommand(campaignId, result, failureReason, null, finishedAt, null));

        assertThat(output.getOut()).contains("형식이 틀린 업데이트 결과를 버립니다", field);
        assertThat(output.getOut()).doesNotContain("RAW-VEHICLE-INPUT");
    }

    @Test
    @DisplayName("결과를 기록한 로그에 차량·캠페인 ID 를 key-value 로 남겨 필드로 검색되게 한다")
    void logsRecordedIdsAsKeyValues() {
        try (LogKeyValueCaptor captor = LogKeyValueCaptor.of(UpdateResultService.class)) {
            service.record(vehicleId, reportOf(campaignId, UpdateStatus.SUCCEEDED, null));

            assertThat(captor.keyValuesOf("업데이트 결과를 기록했습니다"))
                    .containsExactly(entry(LogKeys.VEHICLE_ID, vehicleId), entry(LogKeys.CAMPAIGN_ID, campaignId));
        }
    }

    @Test
    @DisplayName("실패 결과를 기록한 로그에 실패 사유를 key-value 로 남겨 사유별로 집계되게 한다")
    void logsFailureReasonAsKeyValue() {
        try (LogKeyValueCaptor captor = LogKeyValueCaptor.of(UpdateResultService.class)) {
            service.record(vehicleId, reportOf(campaignId, UpdateStatus.FAILED, FailureReason.DOWNLOAD_FAILED));

            assertThat(captor.keyValuesOf("업데이트 결과를 기록했습니다"))
                    .contains(entry(LogKeys.FAILURE_REASON, FailureReason.DOWNLOAD_FAILED.name()));
        }
    }

    @Test
    @DisplayName("실패 상세는 서명 URL 의 쿼리 문자열을 가려 key-value 로만 남기고 메시지에는 넣지 않는다")
    void logsMaskedFailureDetailOnlyAsKeyValue(CapturedOutput output) {
        String detail =
                "Get \"https://cdn.example.com/firmware/model-a/1.0.1/firmware.bin?md5=SIGNATURE&expires=1&kid=k1\":"
                        + " dial tcp: lookup cdn.example.com: server misbehaving";
        try (LogKeyValueCaptor captor = LogKeyValueCaptor.of(UpdateResultService.class)) {
            service.record(
                    vehicleId,
                    new ReportUpdateResultCommand(
                            campaignId, "FAILED", "DOWNLOAD_FAILED", detail, FINISHED_AT.toString(), null));

            assertThat(captor.keyValuesOf("업데이트 결과를 기록했습니다"))
                    .contains(entry(
                            LogKeys.FAILURE_DETAIL,
                            "Get \"https://cdn.example.com/firmware/model-a/1.0.1/firmware.bin?****\":"
                                    + " dial tcp: lookup cdn.example.com: server misbehaving"));
        }
        assertThat(output.getOut()).doesNotContain("server misbehaving", "SIGNATURE");
    }

    @Test
    @DisplayName("결과를 기록하면 업데이트 시도 이력도 남긴다")
    void recordsAttemptHistory() {
        service.record(vehicleId, reportOf(campaignId, UpdateStatus.FAILED, FailureReason.HASH_MISMATCH));

        assertThat(events()).containsExactly("FAILED:HASH_MISMATCH");
    }

    @Test
    @DisplayName("같은 보고가 다시 와도 시도 이력은 하나다")
    void recordsDuplicateAttemptOnce() {
        ReportUpdateResultCommand report = reportOf(campaignId, UpdateStatus.FAILED, FailureReason.HASH_MISMATCH);

        service.record(vehicleId, report);
        service.record(vehicleId, report);

        assertThat(events()).containsExactly("FAILED:HASH_MISMATCH");
    }

    @Test
    @DisplayName("실패 후 재시도로 성공하면 결과는 덮어쓰지만 시도 이력에는 실패가 남는다")
    void keepsFailedAttemptAfterRetry() {
        service.record(vehicleId, reportOf(campaignId, UpdateStatus.FAILED, FailureReason.HASH_MISMATCH));

        service.record(
                vehicleId,
                new ReportUpdateResultCommand(
                        campaignId,
                        "SUCCEEDED",
                        null,
                        null,
                        FINISHED_AT.plusSeconds(60).toString(),
                        null));

        assertThat(results()).containsExactly("SUCCEEDED:null");
        assertThat(events()).containsExactly("FAILED:HASH_MISMATCH", "SUCCEEDED:null");
    }

    @Test
    @DisplayName("버린 보고는 시도 이력에도 남기지 않는다")
    void discardsAttemptOfRejectedReport() {
        service.record(vehicleId, reportOf(Long.MAX_VALUE, UpdateStatus.SUCCEEDED, null));
        service.record(vehicleId, reportOf(campaignId, UpdateStatus.FAILED, null));

        assertThat(allEvents()).isEmpty();
    }

    private static ReportUpdateResultCommand reportOf(Long campaignId, UpdateStatus result, FailureReason reason) {
        String reasonName = reason == null ? null : reason.name();
        return new ReportUpdateResultCommand(campaignId, result.name(), reasonName, null, FINISHED_AT.toString(), null);
    }

    // 영속성 컨텍스트가 아닌 DB 에 실제로 기록된 결과를 확인한다
    @SuppressWarnings("unchecked")
    private List<String> results() {
        return em.createNativeQuery("SELECT CONCAT(result, ':', IFNULL(failure_reason, 'null')) FROM update_result"
                        + " WHERE vehicle_id = :vehicleId AND campaign_id = :campaignId")
                .setParameter("vehicleId", vehicleId)
                .setParameter("campaignId", campaignId)
                .getResultList();
    }

    @SuppressWarnings("unchecked")
    private List<Object> allResults() {
        return em.createNativeQuery("SELECT id FROM update_result").getResultList();
    }

    @SuppressWarnings("unchecked")
    private List<String> events() {
        return em.createNativeQuery("SELECT CONCAT(result, ':', IFNULL(failure_reason, 'null')) FROM vehicle_event"
                        + " WHERE vehicle_id = :vehicleId AND campaign_id = :campaignId ORDER BY finished_at")
                .setParameter("vehicleId", vehicleId)
                .setParameter("campaignId", campaignId)
                .getResultList();
    }

    @SuppressWarnings("unchecked")
    private List<Object> allEvents() {
        return em.createNativeQuery("SELECT id FROM vehicle_event").getResultList();
    }
}
