package com.orbit.server.domain.update.service;

import static com.orbit.server.domain.update.dto.command.ReportProgressCommand.NOT_REPORTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFixture;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.domain.campaign.service.CampaignStatusChangeService;
import com.orbit.server.domain.update.domain.VehicleLocation;
import com.orbit.server.domain.update.dto.command.CheckInCommand;
import com.orbit.server.domain.update.dto.command.ReportUpdateResultCommand;
import com.orbit.server.domain.update.dto.result.CheckInResult;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import com.orbit.server.domain.vehicle.dto.command.RegisterVehicleCommand;
import com.orbit.server.domain.vehicle.service.VehicleRegistrationService;
import com.orbit.server.global.error.InvalidValueException;
import com.orbit.server.global.logging.LogKeyValueCaptor;
import com.orbit.server.global.logging.LogKeys;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, CheckInServiceTest.FixedClockConfig.class})
@Transactional
class CheckInServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-01T12:00:00Z");
    private static final String VEHICLE_ID = "vehicle-001";
    private static final String CHECK_IN_LOG = "체크인을 처리했습니다";
    private static final VehicleLocation SEOUL = new VehicleLocation(37.5665, 126.978);
    private static final VehicleLocation BUSAN = new VehicleLocation(35.1796, 129.0756);

    @Autowired
    private CheckInService service;

    @Autowired
    private VehicleRegistrationService registrationService;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private CampaignStatusChangeService campaignStatusChangeService;

    @Autowired
    private EntityManager em;

    @BeforeEach
    void setUp() {
        registrationService.register(new RegisterVehicleCommand(
                new VehicleExternalId(VEHICLE_ID), new VehicleSpec("model-a", "hw-1", "KR", "factory-1"), "1.0.0"));
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 대상 캠페인이 있으면 캠페인 ID 와 체크인 주기를 알려 준다")
    void returnsTargetCampaign() {
        Long campaignId = registerCampaign("1.0.1", periodAround(NOW));

        CheckInResult result = service.checkIn(new CheckInCommand(VEHICLE_ID, "1.0.0"));

        assertThat(result.updateTarget()).isTrue();
        assertThat(result.targetCampaignId()).contains(campaignId);
        assertThat(result.nextCheckInSeconds()).isEqualTo(30);
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 활성 캠페인이 없으면 대상이 아니다")
    void returnsNotTargetWithoutCampaign() {
        CheckInResult result = service.checkIn(new CheckInCommand(VEHICLE_ID, "1.0.0"));

        assertThat(result.updateTarget()).isFalse();
        assertThat(result.nextCheckInSeconds()).isEqualTo(30);
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 비활성화한 캠페인은 적용 기간 안이어도 대상이 아니다")
    void returnsNotTargetAfterDeactivation() {
        Long campaignId = registerCampaign("1.0.1", periodAround(NOW));
        campaignStatusChangeService.changeStatus(campaignId, CampaignStatus.INACTIVE);

        CheckInResult result = service.checkIn(new CheckInCommand(VEHICLE_ID, "1.0.0"));

        assertThat(result.updateTarget()).isFalse();
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 일시 중지한 캠페인은 적용 기간 안이어도 대상이 아니다")
    void returnsNotTargetWhilePaused() {
        Long campaignId = registerCampaign("1.0.1", periodAround(NOW));
        campaignStatusChangeService.changeStatus(campaignId, CampaignStatus.PAUSED);

        CheckInResult result = service.checkIn(new CheckInCommand(VEHICLE_ID, "1.0.0"));

        assertThat(result.updateTarget()).isFalse();
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 일시 중지했던 캠페인을 재개하면 다시 대상이다")
    void returnsTargetAfterResume() {
        Long campaignId = registerCampaign("1.0.1", periodAround(NOW));
        campaignStatusChangeService.changeStatus(campaignId, CampaignStatus.PAUSED);
        campaignStatusChangeService.changeStatus(campaignId, CampaignStatus.ACTIVE);

        CheckInResult result = service.checkIn(new CheckInCommand(VEHICLE_ID, "1.0.0"));

        assertThat(result.targetCampaignId()).contains(campaignId);
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 주입한 시계의 시각으로 적용 기간을 판정한다")
    void judgesPeriodWithInjectedClock() {
        registerCampaign("1.0.1", periodAround(NOW.plus(Duration.ofDays(7))));

        CheckInResult result = service.checkIn(new CheckInCommand(VEHICLE_ID, "1.0.0"));

        assertThat(result.updateTarget()).isFalse();
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 체크인한 현재 버전과 마지막 체크인 시각을 기록한다")
    void recordsCheckIn() {
        service.checkIn(new CheckInCommand(VEHICLE_ID, "1.0.1"));

        assertThat(stateOf()).containsExactly("1.0.1:true");
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 위치를 보내면 위치와 위치 갱신 시각을 기록한다")
    void recordsLocation() {
        service.checkIn(checkInWithLocation(SEOUL));

        assertThat(locationOf()).containsExactly("37.566500:126.978000:true");
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 위치를 보내지 않으면(GPS 미수신) 이전 위치를 그대로 둔다")
    void keepsPreviousLocationWithoutLocation() {
        service.checkIn(checkInWithLocation(SEOUL));

        service.checkIn(new CheckInCommand(VEHICLE_ID, "1.0.1"));

        assertThat(locationOf()).containsExactly("37.566500:126.978000:true");
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 새 위치를 보내면 이전 위치를 덮어쓴다")
    void overwritesLocation() {
        service.checkIn(checkInWithLocation(SEOUL));

        service.checkIn(checkInWithLocation(BUSAN));

        assertThat(locationOf()).containsExactly("35.179600:129.075600:true");
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 현재 버전이 비어 있으면 거부한다")
    void rejectsBlankVersion() {
        assertThatThrownBy(() -> service.checkIn(new CheckInCommand(VEHICLE_ID, " ")))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("UPDATE-REQ-001: 업데이트 결과가 있으면 상태와 함께 기록한다")
    void recordsLastUpdateWithState() {
        Long campaignId = registerCampaign("1.0.1", periodAround(NOW));
        ReportUpdateResultCommand report =
                new ReportUpdateResultCommand(campaignId, "SUCCEEDED", null, null, NOW.toString(), null);

        CheckInResult result = service.checkIn(
                new CheckInCommand(VEHICLE_ID, "1.0.1", Optional.empty(), Optional.of(report), NOT_REPORTED));

        assertThat(updateResultsOf(campaignId)).containsExactly("SUCCEEDED");
        assertThat(stateOf()).containsExactly("1.0.1:true");
        assertThat(result.updateTarget()).isFalse();
    }

    @Test
    @DisplayName("UPDATE-REQ-001: 업데이트 결과가 없으면 결과를 기록하지 않는다")
    void recordsNoResultWithoutLastUpdate() {
        Long campaignId = registerCampaign("1.0.1", periodAround(NOW));

        service.checkIn(new CheckInCommand(VEHICLE_ID, "1.0.0"));

        assertThat(updateResultsOf(campaignId)).isEmpty();
    }

    @Test
    @DisplayName("UPDATE-REQ-001: 없는 캠페인의 결과가 와도 체크인은 처리한다")
    void checksInWithResultOfMissingCampaign() {
        ReportUpdateResultCommand report =
                new ReportUpdateResultCommand(Long.MAX_VALUE, "SUCCEEDED", null, null, NOW.toString(), null);

        CheckInResult result = service.checkIn(
                new CheckInCommand(VEHICLE_ID, "1.0.1", Optional.empty(), Optional.of(report), NOT_REPORTED));

        assertThat(result.nextCheckInSeconds()).isEqualTo(30);
        assertThat(stateOf()).containsExactly("1.0.1:true");
    }

    @Test
    @DisplayName("UPDATE-POL-001: 업데이트 결과의 형식이 틀려도 결과만 버리고 체크인은 처리한다")
    void checksInWithMalformedLastUpdate() {
        Long campaignId = registerCampaign("1.0.1", periodAround(NOW));
        ReportUpdateResultCommand report =
                new ReportUpdateResultCommand(campaignId, "FAILED", null, null, NOW.toString(), null);

        CheckInResult result = service.checkIn(
                new CheckInCommand(VEHICLE_ID, "1.0.0", Optional.empty(), Optional.of(report), NOT_REPORTED));

        assertThat(result.targetCampaignId()).contains(campaignId);
        assertThat(stateOf()).containsExactly("1.0.0:true");
        assertThat(updateResultsOf(campaignId)).isEmpty();
    }

    // 영속성 컨텍스트가 아닌 DB 에 실제로 기록된 결과를 확인한다
    @SuppressWarnings("unchecked")
    private List<String> updateResultsOf(Long campaignId) {
        em.flush();
        return em.createNativeQuery("SELECT result FROM update_result WHERE campaign_id = :campaignId")
                .setParameter("campaignId", campaignId)
                .getResultList();
    }

    private Long registerCampaign(String targetVersion, CampaignPeriod period) {
        Artifact artifact = ArtifactFixture.of("model-a", targetVersion);
        em.persist(artifact);
        CampaignTarget target = new CampaignTarget("model-a", Set.of("hw-1"), Set.of("KR"), Set.of());
        CampaignCondition condition = new CampaignCondition(target, VersionRange.unbounded(), period);
        Long campaignId = campaignRepository
                .save(new Campaign(new CampaignName("campaign"), artifact.getId(), condition))
                .getId();
        em.flush();
        em.clear();
        return campaignId;
    }

    private static CampaignPeriod periodAround(Instant time) {
        return new CampaignPeriod(time.minus(Duration.ofHours(1)), time.plus(Duration.ofHours(1)));
    }

    private static CheckInCommand checkInWithLocation(VehicleLocation location) {
        return new CheckInCommand(VEHICLE_ID, "1.0.1", Optional.of(location), Optional.empty(), NOT_REPORTED);
    }

    // 영속성 컨텍스트가 아닌 DB 에 실제로 저장된 위치를 확인한다
    @SuppressWarnings("unchecked")
    private List<String> locationOf() {
        em.flush();
        return em.createNativeQuery(
                        "SELECT CONCAT(s.latitude, ':', s.longitude, ':',"
                                + " IF(s.location_updated_at IS NULL, 'false', 'true'))"
                                + " FROM vehicle_state s JOIN vehicle v ON v.id = s.vehicle_id WHERE v.external_id = :vehicleId")
                .setParameter("vehicleId", VEHICLE_ID)
                .getResultList();
    }

    @Test
    @DisplayName("#255: 대상 캠페인이 있는 체크인은 차량·캠페인 ID 와 현재 버전을 DEBUG 로 남긴다")
    void logsCheckInWithTargetCampaignAtDebug() {
        Long campaignId = registerCampaign("1.0.1", periodAround(NOW));

        try (LogKeyValueCaptor logs = LogKeyValueCaptor.of(CheckInService.class)) {
            service.checkIn(new CheckInCommand(VEHICLE_ID, "1.0.0"));

            assertThat(logs.levelOf(CHECK_IN_LOG)).isEqualTo(Level.DEBUG);
            // 차량은 요청 경로의 외부 식별자가 아니라 다른 로그와 같은 내부 ID 로 남는다
            assertThat(logs.keyValuesOf(CHECK_IN_LOG))
                    .containsOnlyKeys(LogKeys.VEHICLE_ID, LogKeys.CAMPAIGN_ID)
                    .hasEntrySatisfying(LogKeys.VEHICLE_ID, id -> assertThat(id).isInstanceOf(Long.class))
                    .containsEntry(LogKeys.CAMPAIGN_ID, campaignId);
            assertThat(logs.formattedMessageOf(CHECK_IN_LOG))
                    .endsWith("현재 버전=1.0.0, 대상 캠페인 있음=true")
                    .doesNotContain(VEHICLE_ID);
        }
    }

    @Test
    @DisplayName("#255: 대상 캠페인이 없는 체크인은 캠페인 ID 없이 대상 없음으로 남긴다")
    void logsCheckInWithoutTargetCampaign() {
        try (LogKeyValueCaptor logs = LogKeyValueCaptor.of(CheckInService.class)) {
            service.checkIn(new CheckInCommand(VEHICLE_ID, "1.0.0"));

            assertThat(logs.keyValuesOf(CHECK_IN_LOG)).containsOnlyKeys(LogKeys.VEHICLE_ID);
            assertThat(logs.formattedMessageOf(CHECK_IN_LOG)).endsWith("대상 캠페인 있음=false");
        }
    }

    // 영속성 컨텍스트가 아닌 DB 에 실제로 저장된 상태를 확인한다
    @SuppressWarnings("unchecked")
    private List<String> stateOf() {
        em.flush();
        return em.createNativeQuery(
                        "SELECT CONCAT(s.current_version, ':', IF(s.last_seen_at IS NULL, 'false', 'true'))"
                                + " FROM vehicle_state s JOIN vehicle v ON v.id = s.vehicle_id WHERE v.external_id = :vehicleId")
                .setParameter("vehicleId", VEHICLE_ID)
                .getResultList();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
