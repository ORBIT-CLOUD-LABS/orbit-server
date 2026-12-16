package com.orbit.server.domain.campaign.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;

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
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicyFixture;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelectionMethod;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.monitoring.service.CampaignStatsService;
import com.orbit.server.global.error.BusinessException;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class CampaignDeletionServiceTest {

    private static final Instant START_AT = Instant.parse("2026-10-01T00:00:00Z");
    // campaign 을 FK 로 참조하는 테이블
    private static final List<String> DEPENDENT_TABLES = List.of(
            "campaign_target_hw_version",
            "campaign_target_region",
            "campaign_target_factory",
            "campaign_rollout_stage",
            "campaign_rollout_priority",
            "update_result",
            "vehicle_event");

    @Autowired
    private CampaignDeletionService service;

    // 진행 중 차량 수는 별도 트랜잭션에서 세어 이 테스트의 커밋하지 않은 데이터를 보지 못하므로 값을 정해 준다
    @MockitoSpyBean
    private CampaignStatsService campaignStatsService;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("#239: 캠페인을 삭제하면 대상 조건·카나리 정책·업데이트 결과·업데이트 이벤트도 함께 지운다")
    void deletesCampaignWithItsData() {
        // given
        Long campaignId = persistCampaignWithData(persistArtifact(), "vehicle-001");

        // when
        service.delete(campaignId);

        // then
        assertThat(countCampaigns(campaignId)).isZero();
        assertThat(DEPENDENT_TABLES)
                .allSatisfy(table -> assertThat(countRows(table, campaignId)).isZero());
    }

    // 삭제는 업데이트 결과·이벤트를 FK 의 ON DELETE CASCADE 에 맡기므로, 새 테이블이 campaign 을 참조하며 CASCADE 를 빠뜨리면
    // 그 테이블에 행이 있는 캠페인을 지울 때 실패한다. 위 테스트의 목록만으로는 새 테이블을 놓치므로 스키마에서 직접 확인한다
    @Test
    @DisplayName("#239: campaign 을 참조하는 FK 는 모두 캠페인과 함께 지워지도록 CASCADE 다")
    void everyForeignKeyToCampaignCascades() {
        @SuppressWarnings("unchecked")
        List<String> rules = entityManager
                .createNativeQuery("SELECT CONCAT(TABLE_NAME, ':', DELETE_RULE)"
                        + " FROM information_schema.REFERENTIAL_CONSTRAINTS"
                        + " WHERE CONSTRAINT_SCHEMA = DATABASE() AND REFERENCED_TABLE_NAME = 'campaign'")
                .getResultList();

        assertThat(rules)
                .containsExactlyInAnyOrderElementsOf(DEPENDENT_TABLES.stream()
                        .map(table -> table + ":CASCADE")
                        .toList());
    }

    @Test
    @DisplayName("#239: 같은 파일을 쓰는 다른 캠페인과 그 캠페인의 데이터는 지우지 않는다")
    void keepsOtherCampaigns() {
        // given
        Long artifactId = persistArtifact();
        Long campaignId = persistCampaignWithData(artifactId, "vehicle-001");
        Long otherCampaignId = persistCampaignWithData(artifactId, "vehicle-002");

        // when
        service.delete(campaignId);

        // then
        assertThat(countCampaigns(otherCampaignId)).isOne();
        assertThat(DEPENDENT_TABLES)
                .allSatisfy(
                        table -> assertThat(countRows(table, otherCampaignId)).isPositive());
    }

    @Test
    @DisplayName("#274: 삭제 로그로 함께 지워지는 결과 수와 결과를 보고하지 않은 진행 중 차량 수를 남긴다")
    void logsResultCountsBeforeDeleting(CapturedOutput output) {
        // given
        Long campaignId = persistCampaignWithData(persistArtifact(), "vehicle-001");
        willReturn(3L).given(campaignStatsService).countInProgress(campaignId);

        // when
        service.delete(campaignId);

        // then
        assertThat(output.getOut())
                .contains("캠페인과 함께 결과를 지웁니다: campaignId=" + campaignId + ", 성공=1, 실패=0, 결과 미보고 진행 중 차량=3");
    }

    // 진행 중 차량 수는 무거운 집계라 별도 트랜잭션에서 세고, 로그를 남기려다 삭제를 막지 않는다
    @Test
    @DisplayName("#274: 진행 중 차량 수를 세지 못해도 캠페인을 지우고 알 수 없음으로 남긴다")
    void deletesEvenWhenInProgressCountFails(CapturedOutput output) {
        // given
        Long campaignId = persistCampaignWithData(persistArtifact(), "vehicle-001");
        willThrow(new QueryTimeoutException("시간 초과"))
                .given(campaignStatsService)
                .countInProgress(campaignId);

        // when
        service.delete(campaignId);

        // then
        assertThat(countCampaigns(campaignId)).isZero();
        assertThat(output.getOut()).contains("결과 미보고 진행 중 차량=알 수 없음");
    }

    @ParameterizedTest
    @EnumSource(
            value = CampaignStatus.class,
            names = {"ACTIVE", "PAUSED"})
    @DisplayName("#274: 진행 중(활성·일시 중지)인 캠페인은 CAMPAIGN_IN_PROGRESS 로 거부하고 아무것도 지우지 않는다")
    void rejectsCampaignInProgress(CampaignStatus status) {
        // given
        Long campaignId = persistCampaignWithData(persistArtifact(), "vehicle-001", status);

        // when
        assertThatThrownBy(() -> service.delete(campaignId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(CampaignErrorCode.CAMPAIGN_IN_PROGRESS);

        // then
        assertThat(countCampaigns(campaignId)).isOne();
        assertThat(DEPENDENT_TABLES)
                .allSatisfy(table -> assertThat(countRows(table, campaignId)).isPositive());
    }

    @Test
    @DisplayName("#239: 없는 캠페인이면 CAMPAIGN_NOT_FOUND 로 거부한다")
    void rejectsUnknownCampaign() {
        assertThatThrownBy(() -> service.delete(Long.MAX_VALUE))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(CampaignErrorCode.CAMPAIGN_NOT_FOUND);
    }

    private Long persistArtifact() {
        Artifact artifact = ArtifactFixture.of("model-a", "1.0.1");
        entityManager.persist(artifact);
        return artifact.getId();
    }

    // 삭제할 수 있는 비활성 캠페인이다 (#274)
    private Long persistCampaignWithData(Long artifactId, String vehicleId) {
        return persistCampaignWithData(artifactId, vehicleId, CampaignStatus.INACTIVE);
    }

    // 딸린 테이블마다 행이 하나 이상 생기도록 대상 조건과 카나리 정책을 모두 채운 캠페인이다.
    // 결과와 이벤트는 체크인 대신 직접 넣는다. 세션 시간대는 UTC 로 고정돼 있다
    private Long persistCampaignWithData(Long artifactId, String vehicleId, CampaignStatus status) {
        CampaignCondition condition = new CampaignCondition(
                new CampaignTarget("model-a", Set.of("hw-1"), Set.of("KR"), Set.of("factory-1")),
                VersionRange.unbounded(),
                new CampaignPeriod(START_AT, START_AT.plus(Duration.ofDays(7))));
        RolloutPolicy policy = RolloutPolicyFixture.prioritizing(RolloutSelectionMethod.REGION_PRIORITY, "KR");
        Campaign campaign = new Campaign(
                new CampaignName("campaign"), artifactId, condition, policy, new StageAudience(0, 0), START_AT);
        campaign.changeStatus(status, START_AT);
        entityManager.persist(campaign);
        Long vehicleKey = persistVehicle(vehicleId);
        for (String table : List.of("update_result", "vehicle_event")) {
            entityManager
                    .createNativeQuery("INSERT INTO " + table + " (vehicle_id, campaign_id, result, finished_at)"
                            + " VALUES (:vehicleKey, :campaignId, 'SUCCEEDED', '2026-10-01 10:00:00')")
                    .setParameter("vehicleKey", vehicleKey)
                    .setParameter("campaignId", campaign.getId())
                    .executeUpdate();
        }
        return campaign.getId();
    }

    private Long persistVehicle(String vehicleId) {
        entityManager
                .createNativeQuery("INSERT INTO vehicle (external_id, model, hw_version, region, factory)"
                        + " VALUES (:vehicleId, 'model-a', 'hw-1', 'KR', 'factory-1')")
                .setParameter("vehicleId", vehicleId)
                .executeUpdate();
        return ((Number) entityManager
                        .createNativeQuery("SELECT id FROM vehicle WHERE external_id = :vehicleId")
                        .setParameter("vehicleId", vehicleId)
                        .getSingleResult())
                .longValue();
    }

    private long countCampaigns(Long campaignId) {
        return count("SELECT COUNT(*) FROM campaign WHERE id = :campaignId", campaignId);
    }

    private long countRows(String table, Long campaignId) {
        return count("SELECT COUNT(*) FROM " + table + " WHERE campaign_id = :campaignId", campaignId);
    }

    // 영속성 컨텍스트가 아닌 DB 에 실제로 저장된 결과를 확인한다
    private long count(String sql, Long campaignId) {
        entityManager.flush();
        return ((Number) entityManager
                        .createNativeQuery(sql)
                        .setParameter("campaignId", campaignId)
                        .getSingleResult())
                .longValue();
    }
}
