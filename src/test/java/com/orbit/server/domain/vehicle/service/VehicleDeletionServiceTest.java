package com.orbit.server.domain.vehicle.service;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import com.orbit.server.domain.vehicle.dto.command.RegisterVehicleCommand;
import com.orbit.server.domain.vehicle.dto.result.VehicleRegistrationResult;
import com.orbit.server.domain.vehicle.exception.VehicleErrorCode;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.security.AuthErrorCode;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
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
class VehicleDeletionServiceTest {

    private static final String VEHICLE_ID = "vehicle-001";
    private static final String OTHER_VEHICLE_ID = "vehicle-002";
    private static final Instant START_AT = Instant.parse("2026-10-01T00:00:00Z");
    // vehicle 을 FK 로 참조하는 테이블
    private static final List<String> DEPENDENT_TABLES =
            List.of("vehicle_credential", "vehicle_state", "update_result", "vehicle_event");

    @Autowired
    private VehicleDeletionService service;

    @Autowired
    private VehicleRegistrationService registrationService;

    @Autowired
    private VehicleAuthenticationService authenticationService;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("#213: 차량을 삭제하면 토큰·현재 상태·업데이트 결과·업데이트 이벤트도 함께 지운다")
    void deletesVehicleWithItsData() {
        // given
        Long vehicleKey = registerWithResult(VEHICLE_ID);

        // when
        service.delete(VEHICLE_ID);

        // then
        assertThat(countVehicles(vehicleKey)).isZero();
        assertThat(DEPENDENT_TABLES)
                .allSatisfy(table -> assertThat(countRows(table, vehicleKey)).isZero());
    }

    // 삭제는 딸린 데이터를 FK 의 ON DELETE CASCADE 에 맡기므로, 새 테이블이 vehicle 을 참조하며 CASCADE 를 빠뜨리면
    // 그 테이블에 행이 있는 차량을 지울 때 실패한다. 위 테스트의 목록만으로는 새 테이블을 놓치므로 스키마에서 직접 확인한다
    @Test
    @DisplayName("#213: vehicle 을 참조하는 FK 는 모두 차량과 함께 지워지도록 CASCADE 다")
    void everyForeignKeyToVehicleCascades() {
        @SuppressWarnings("unchecked")
        List<String> rules = entityManager
                .createNativeQuery("SELECT CONCAT(TABLE_NAME, ':', DELETE_RULE)"
                        + " FROM information_schema.REFERENTIAL_CONSTRAINTS"
                        + " WHERE CONSTRAINT_SCHEMA = DATABASE() AND REFERENCED_TABLE_NAME = 'vehicle'")
                .getResultList();

        assertThat(rules)
                .containsExactlyInAnyOrderElementsOf(DEPENDENT_TABLES.stream()
                        .map(table -> table + ":CASCADE")
                        .toList());
    }

    @Test
    @DisplayName("#213: 다른 차량과 그 차량의 데이터는 지우지 않는다")
    void keepsOtherVehicles() {
        // given
        register(VEHICLE_ID);
        Long otherVehicleKey = registerWithResult(OTHER_VEHICLE_ID);

        // when
        service.delete(VEHICLE_ID);

        // then
        assertThat(countVehicles(otherVehicleKey)).isOne();
        assertThat(DEPENDENT_TABLES)
                .allSatisfy(
                        table -> assertThat(countRows(table, otherVehicleKey)).isOne());
    }

    @Test
    @DisplayName("#213: 삭제한 차량의 토큰으로는 인증할 수 없다")
    void rejectsTokenOfDeletedVehicle() {
        // given
        String token = register(VEHICLE_ID).vehicleToken().value();

        // when
        service.delete(VEHICLE_ID);

        // then
        assertThatThrownBy(() -> authenticationService.authenticate(token, VEHICLE_ID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(AuthErrorCode.UNAUTHORIZED);
    }

    @Test
    @DisplayName("#213: 삭제한 뒤 같은 식별자로 등록하면 새 차량으로 등록한다")
    void registersDeletedVehicleAsNew() {
        // given
        register(VEHICLE_ID);
        service.delete(VEHICLE_ID);

        // when
        VehicleRegistrationResult result = register(VEHICLE_ID);

        // then
        assertThat(result.created()).isTrue();
    }

    @Test
    @DisplayName("#213: 없는 차량이면 VEHICLE_NOT_FOUND 로 거부한다")
    void rejectsUnknownVehicle() {
        assertThatThrownBy(() -> service.delete(VEHICLE_ID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(VehicleErrorCode.VEHICLE_NOT_FOUND);
    }

    private VehicleRegistrationResult register(String vehicleId) {
        return registrationService.register(new RegisterVehicleCommand(
                new VehicleExternalId(vehicleId), new VehicleSpec("model-a", "hw-1", "KR", "factory-1"), "1.0.0"));
    }

    // 등록으로 토큰·현재 상태가 생기고, 결과와 이벤트는 체크인 대신 직접 넣는다. 세션 시간대는 UTC 로 고정돼 있다
    private Long registerWithResult(String vehicleId) {
        register(vehicleId);
        Long vehicleKey = ((Number) entityManager
                        .createNativeQuery("SELECT id FROM vehicle WHERE external_id = :vehicleId")
                        .setParameter("vehicleId", vehicleId)
                        .getSingleResult())
                .longValue();
        Long campaignId = persistCampaign();
        for (String table : List.of("update_result", "vehicle_event")) {
            entityManager
                    .createNativeQuery("INSERT INTO " + table + " (vehicle_id, campaign_id, result, finished_at)"
                            + " VALUES (:vehicleKey, :campaignId, 'SUCCEEDED', '2026-10-01 10:00:00')")
                    .setParameter("vehicleKey", vehicleKey)
                    .setParameter("campaignId", campaignId)
                    .executeUpdate();
        }
        return vehicleKey;
    }

    private Long persistCampaign() {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.0.1");
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        entityManager.persist(artifact);
        CampaignCondition condition = new CampaignCondition(
                new CampaignTarget("model-a", null, null, null),
                VersionRange.unbounded(),
                new CampaignPeriod(START_AT, START_AT.plus(Duration.ofDays(7))));
        Campaign campaign = new Campaign(new CampaignName("campaign"), artifact.getId(), condition);
        entityManager.persist(campaign);
        return campaign.getId();
    }

    private long countVehicles(Long vehicleKey) {
        return count("SELECT COUNT(*) FROM vehicle WHERE id = :vehicleKey", vehicleKey);
    }

    private long countRows(String table, Long vehicleKey) {
        return count("SELECT COUNT(*) FROM " + table + " WHERE vehicle_id = :vehicleKey", vehicleKey);
    }

    // 영속성 컨텍스트가 아닌 DB 에 실제로 저장된 결과를 확인한다
    private long count(String sql, Long vehicleKey) {
        entityManager.flush();
        return ((Number) entityManager
                        .createNativeQuery(sql)
                        .setParameter("vehicleKey", vehicleKey)
                        .getSingleResult())
                .longValue();
    }
}
