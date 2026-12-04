package com.orbit.server.domain.campaign.service;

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
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.domain.change.CampaignChange;
import com.orbit.server.domain.campaign.domain.change.CampaignChangeAction;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicyFixture;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotion;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotionMode;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelection;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelectionMethod;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStages;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.campaign.dto.result.CampaignDetail;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.domain.vehicle.domain.Vehicle;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import com.orbit.server.domain.vehicle.repository.VehicleRepository;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.error.InvalidValueException;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class RolloutPromotionServiceTest {

    // 대상 수가 결과에 영향을 주지 않는 테스트에서 쓴다
    private static final StageAudience NO_VEHICLES = new StageAudience(0, 0);

    @Autowired
    private RolloutPromotionService service;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private EntityManager em;

    @Autowired
    private Clock clock;

    @Test
    @DisplayName("#191: 승격하면 다음 단계·시작 시각·마지막 변경 사유를 저장하고 상세를 돌려준다")
    void promotesToNextStage() {
        Instant before = clock.instant();
        Long campaignId = saveAndClear(RolloutPolicyFixture.ratio(), currentPeriod());

        CampaignDetail detail = service.promote(campaignId, 1);

        assertThat(detail.rollout().currentStage()).isEqualTo(2);
        Campaign found = reload(campaignId);
        CampaignRollout rollout = found.getRollout().orElseThrow();
        assertThat(rollout.getCurrentStage()).isEqualTo(2);
        assertThat(rollout.getStageStartedAt()).isAfterOrEqualTo(before);
        assertThat(found.getLastChange())
                .contains(CampaignChange.manual(CampaignChangeAction.PROMOTED, rollout.getStageStartedAt()));
    }

    @Test
    @DisplayName("#191: 다음 단계의 경계는 승격할 때 센 대상 수로 계산한다")
    void computesCutoffsWithCountedAudience() {
        // model-a 10대 중 KR 1대. 2단계 10% = 1대 = KR 전체이고 나머지는 새로 받지 않는다.
        // 나머지의 경계는 차량 없이 시작한 1단계(1% = 버킷 10,000)보다 낮아지지 않는다
        saveVehicle("KR");
        IntStream.range(0, 9).forEach(i -> saveVehicle("US"));
        RolloutPolicy policy = RolloutPolicyFixture.prioritizing(RolloutSelectionMethod.REGION_PRIORITY, "KR");
        Long campaignId = saveAndClear(policy, currentPeriod());

        service.promote(campaignId, 1);

        CampaignRollout rollout = reload(campaignId).getRollout().orElseThrow();
        assertThat(rollout.includes(new RolloutBucket(RolloutBucket.SIZE - 1), "KR", "factory-1"))
                .isTrue();
        assertThat(rollout.includes(new RolloutBucket(10_000), "US", "factory-1"))
                .isFalse();
    }

    @Test
    @DisplayName("#191: 승격 방식이 자동이어도 수동으로 승격할 수 있다")
    void promotesAutoRolloutManually() {
        RolloutPolicy policy = new RolloutPolicy(
                new RolloutSelection(RolloutSelectionMethod.RATIO, null),
                new RolloutStages(List.of(1, 10, 100)),
                new RolloutPromotion(RolloutPromotionMode.AUTO, new AutoPromotionCondition(95, 10, 60)),
                null);
        Long campaignId = saveAndClear(policy, currentPeriod());

        service.promote(campaignId, 1);

        assertThat(reload(campaignId).getRollout().orElseThrow().getCurrentStage())
                .isEqualTo(2);
    }

    @Test
    @DisplayName("#191: 캠페인이 없으면 CAMPAIGN_NOT_FOUND")
    void rejectsNotFound() {
        assertRejected(Long.MAX_VALUE, 1, CampaignErrorCode.CAMPAIGN_NOT_FOUND);
    }

    @Test
    @DisplayName("#191: 카나리 정책이 없으면 ROLLOUT_NOT_CONFIGURED")
    void rejectsWithoutRollout() {
        Long campaignId = saveAndClear(null, currentPeriod());

        assertRejected(campaignId, 1, CampaignErrorCode.ROLLOUT_NOT_CONFIGURED);
        assertThat(reload(campaignId).getLastChange()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = CampaignStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("#191: 일시 중지·비활성 캠페인이면 CAMPAIGN_NOT_PROMOTABLE 이고 승격하지 않는다")
    void rejectsWhenNotActive(CampaignStatus status) {
        Long campaignId = saveAndClear(RolloutPolicyFixture.ratio(), currentPeriod());
        em.find(Campaign.class, campaignId).changeStatus(status, clock.instant());
        em.flush();

        assertRejected(campaignId, 1, CampaignErrorCode.CAMPAIGN_NOT_PROMOTABLE);
        assertThat(reload(campaignId).getRollout().orElseThrow().getCurrentStage())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("#191: 적용 기간이 끝났으면 CAMPAIGN_NOT_PROMOTABLE")
    void rejectsAfterPeriod() {
        Instant now = clock.instant();
        Long campaignId = saveAndClear(
                RolloutPolicyFixture.ratio(),
                new CampaignPeriod(now.minus(Duration.ofDays(2)), now.minus(Duration.ofDays(1))));

        assertRejected(campaignId, 1, CampaignErrorCode.CAMPAIGN_NOT_PROMOTABLE);
    }

    @Test
    @DisplayName("#191: 지금 단계가 요청한 단계가 아니면 ROLLOUT_STAGE_CHANGED 이고 한 단계 더 올리지 않는다")
    void rejectsStaleStage() {
        Long campaignId = saveAndClear(RolloutPolicyFixture.ratio(), currentPeriod());
        service.promote(campaignId, 1);

        assertRejected(campaignId, 1, CampaignErrorCode.ROLLOUT_STAGE_CHANGED);
        assertThat(reload(campaignId).getRollout().orElseThrow().getCurrentStage())
                .isEqualTo(2);
    }

    @Test
    @DisplayName("#191: 정책에 없는 단계를 요청하면 단계가 바뀐 것이 아니라 InvalidValueException 이다")
    void rejectsStageBeyondStageCount() {
        Long campaignId = saveAndClear(RolloutPolicyFixture.ratio(), currentPeriod());

        assertThatThrownBy(() -> service.promote(campaignId, 4)).isInstanceOf(InvalidValueException.class);
        assertThat(reload(campaignId).getRollout().orElseThrow().getCurrentStage())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("#191: 마지막 단계면 ROLLOUT_LAST_STAGE")
    void rejectsAtLastStage() {
        Long campaignId = saveAndClear(RolloutPolicyFixture.ratio(), currentPeriod());
        service.promote(campaignId, 1);
        service.promote(campaignId, 2);

        assertRejected(campaignId, 3, CampaignErrorCode.ROLLOUT_LAST_STAGE);
    }

    private void assertRejected(Long campaignId, int fromStage, CampaignErrorCode errorCode) {
        assertThatThrownBy(() -> service.promote(campaignId, fromStage))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", errorCode);
    }

    // 승격은 지금 시각이 적용 기간 안이어야 하므로 주입된 시계 기준으로 기간을 잡는다
    private CampaignPeriod currentPeriod() {
        Instant now = clock.instant();
        return new CampaignPeriod(now.minus(Duration.ofHours(1)), now.plus(Duration.ofDays(1)));
    }

    private void saveVehicle(String region) {
        vehicleRepository.save(new Vehicle(
                new VehicleExternalId("vehicle-" + UUID.randomUUID()),
                new VehicleSpec("model-a", "hw-1", region, "factory-1")));
    }

    // policy 가 null 이면 카나리 정책 없는 캠페인. 첫 단계는 대상 수와 상관없게 차량 없이 시작한다
    private Long saveAndClear(RolloutPolicy policy, CampaignPeriod period) {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.1.0");
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        em.persist(artifact);
        CampaignCondition condition = new CampaignCondition(
                new CampaignTarget("model-a", Set.of(), Set.of(), Set.of()), VersionRange.unbounded(), period);
        Campaign campaign = policy == null
                ? new Campaign(new CampaignName("campaign"), artifact.getId(), condition)
                : new Campaign(
                        new CampaignName("campaign"),
                        artifact.getId(),
                        condition,
                        policy,
                        NO_VEHICLES,
                        period.startAt());
        campaignRepository.save(campaign);
        em.flush();
        em.clear();
        return campaign.getId();
    }

    // 변경 감지로 UPDATE 가 나갔는지 보도록 영속성 컨텍스트를 비우고 DB 에서 다시 읽는다
    private Campaign reload(Long campaignId) {
        em.flush();
        em.clear();
        return campaignRepository.findById(campaignId).orElseThrow();
    }
}
