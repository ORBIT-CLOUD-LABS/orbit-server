package com.orbit.server.domain.campaign.service;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.QueryCounter;
import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.domain.ArtifactRevocation;
import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicyFixture;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelectionMethod;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.campaign.dto.command.ReportedVehicleCommand;
import com.orbit.server.domain.campaign.dto.result.AutoPromotionProgressDetail;
import com.orbit.server.domain.campaign.dto.result.CampaignChangeDetail;
import com.orbit.server.domain.campaign.dto.result.CampaignRolloutProgress;
import com.orbit.server.domain.campaign.dto.result.StageProgress;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.global.error.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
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
class CampaignTargetingServiceTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant NOW = START.plus(Duration.ofHours(1));
    private static final CampaignPeriod PERIOD = new CampaignPeriod(START, START.plus(Duration.ofDays(1)));
    private static final String VEHICLE_ID = "vehicle-001";
    private static final TargetVehicleCriteria VEHICLE =
            new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-1", "KR", "factory-1", "1.0.0");
    private static final int ACTIVE_CAMPAIGNS = 5;
    // RolloutPolicyFixture 의 단계 [1, 10, 100] 경계를 버킷으로 바꾼 값
    private static final int ONE_PERCENT = RolloutBucket.SIZE / 100;
    private static final int TEN_PERCENT = RolloutBucket.SIZE / 10;
    // 비율 방식은 대상 수를 쓰지 않는다
    private static final StageAudience NO_VEHICLES = new StageAudience(0, 0);

    @Autowired
    private CampaignTargetingService service;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private EntityManager em;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    @DisplayName("VEHICLE-POL-001: 조건을 모두 만족하는 활성 캠페인을 대상으로 고른다")
    void findsMatchingCampaign() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());

        assertThat(findTarget(VEHICLE)).contains(campaignId);
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 활성 캠페인이 없으면 대상이 아니다")
    void findsNothingWithoutActiveCampaign() {
        assertThat(findTarget(VEHICLE)).isEmpty();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 대상 조건이 맞지 않으면 대상이 아니다")
    void findsNothingWhenConditionMismatches() {
        register("1.0.1", VersionRange.unbounded());

        assertThat(findTarget(new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-9", "KR", "factory-1", "1.0.0")))
                .isEmpty();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 생산 공장이 대상 공장에 없으면 대상이 아니다")
    void findsNothingWhenFactoryMismatches() {
        register("1.0.1", VersionRange.unbounded());

        assertThat(findTarget(new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-1", "KR", "factory-9", "1.0.0")))
                .isEmpty();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 현재 버전이 이미 목표 버전이면 대상이 아니다")
    void findsNothingWhenAlreadyOnTargetVersion() {
        register("1.0.1", VersionRange.unbounded());

        assertThat(findTarget(new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-1", "KR", "factory-1", "1.0.1.0")))
                .isEmpty();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 현재 버전이 목표 버전보다 높으면 대상이 아니다")
    void findsNothingWhenAboveTargetVersion() {
        register("1.0.1", VersionRange.unbounded());

        assertThat(findTarget(new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-1", "KR", "factory-1", "1.0.2")))
                .isEmpty();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 여러 캠페인이 맞으면 목표 버전이 숫자로 가장 높은 캠페인을 고른다")
    void prefersHighestTargetVersion() {
        Long higher = register("1.0.10", VersionRange.unbounded());
        register("1.0.9", VersionRange.unbounded());

        assertThat(findTarget(VEHICLE)).contains(higher);
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 목표 버전이 같으면 나중에 등록한 캠페인을 고른다")
    void prefersLaterCampaignOnSameTargetVersion() {
        Long artifactId = saveArtifact("1.0.1");
        register(artifactId, VersionRange.unbounded());
        Long later = register(artifactId, new VersionRange("1.0.0", null));

        assertThat(findTarget(VEHICLE)).contains(later);
    }

    @Test
    @DisplayName("#220: 파일을 폐기한 캠페인은 활성이어도 후보에서 빼고 다음 캠페인을 고른다")
    void skipsCampaignOfRevokedArtifact() {
        Long revokedArtifactId = saveArtifact("1.0.2");
        register(revokedArtifactId, VersionRange.unbounded());
        Long lower = register("1.0.1", VersionRange.unbounded());
        revoke(revokedArtifactId);

        assertThat(findTarget(VEHICLE)).contains(lower);
    }

    @Test
    @DisplayName("UPDATE-REQ-001: 등록한 캠페인이면 있다고 확인한다")
    void confirmsRegisteredCampaign() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());

        assertThat(service.exists(campaignId)).isTrue();
    }

    @Test
    @DisplayName("UPDATE-REQ-001: 등록하지 않은 캠페인이면 없다고 확인한다")
    void confirmsMissingCampaign() {
        assertThat(service.exists(Long.MAX_VALUE)).isFalse();
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 요청한 캠페인의 대상이면 배포할 파일을 돌려준다")
    void getsArtifactOfTargetCampaign() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());

        ArtifactSummary artifact = getTargetArtifact(campaignId, VEHICLE, NOW);

        assertThat(artifact.version()).isEqualTo("1.0.1");
        assertThat(artifact.path()).isEqualTo("/firmware/model-a/1.0.1/firmware.bin");
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 더 높은 버전의 캠페인이 있어도 요청한 캠페인의 파일을 돌려준다")
    void getsRequestedCampaignEvenIfHigherExists() {
        Long requested = register("1.0.1", VersionRange.unbounded());
        register("1.0.2", VersionRange.unbounded());

        assertThat(getTargetArtifact(requested, VEHICLE, NOW).version()).isEqualTo("1.0.1");
    }

    @Test
    @DisplayName("MANIFEST-REQ-001: 캠페인이 없으면 CAMPAIGN_NOT_FOUND")
    void rejectsMissingCampaign() {
        assertRejected(Long.MAX_VALUE, VEHICLE, NOW, CampaignErrorCode.CAMPAIGN_NOT_FOUND);
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 비활성 캠페인이면 CAMPAIGN_INACTIVE")
    void rejectsInactiveCampaign() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());
        updateStatus(campaignId, CampaignStatus.INACTIVE);

        assertRejected(campaignId, VEHICLE, NOW, CampaignErrorCode.CAMPAIGN_INACTIVE);
    }

    @Test
    @DisplayName("#220: 활성 캠페인이어도 파일을 폐기했으면 CAMPAIGN_INACTIVE")
    void rejectsCampaignOfRevokedArtifact() {
        Long artifactId = saveArtifact("1.0.1");
        Long campaignId = register(artifactId, VersionRange.unbounded());
        revoke(artifactId);

        assertRejected(campaignId, VEHICLE, NOW, CampaignErrorCode.CAMPAIGN_INACTIVE);
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 적용 기간 시작 전이면 CAMPAIGN_INACTIVE")
    void rejectsBeforeStart() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());

        assertRejected(campaignId, VEHICLE, START.minusMillis(1), CampaignErrorCode.CAMPAIGN_INACTIVE);
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 적용 기간이 끝났으면 CAMPAIGN_INACTIVE")
    void rejectsAfterEnd() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());

        assertRejected(campaignId, VEHICLE, PERIOD.endAt(), CampaignErrorCode.CAMPAIGN_INACTIVE);
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 일시 중지한 캠페인이면 CAMPAIGN_PAUSED")
    void rejectsPausedCampaign() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());
        updateStatus(campaignId, CampaignStatus.PAUSED);

        assertRejected(campaignId, VEHICLE, NOW, CampaignErrorCode.CAMPAIGN_PAUSED);
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 일시 중지했어도 적용 기간이 끝났으면 CAMPAIGN_INACTIVE")
    void rejectsPausedCampaignAfterEndAsInactive() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());
        updateStatus(campaignId, CampaignStatus.PAUSED);

        assertRejected(campaignId, VEHICLE, PERIOD.endAt(), CampaignErrorCode.CAMPAIGN_INACTIVE);
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 일시 중지하면서 대상도 아니면 CAMPAIGN_PAUSED 를 먼저 응답한다")
    void rejectsPausedBeforeNotTarget() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());
        updateStatus(campaignId, CampaignStatus.PAUSED);

        assertRejected(
                campaignId,
                new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-9", "KR", "factory-1", "1.0.0"),
                NOW,
                CampaignErrorCode.CAMPAIGN_PAUSED);
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 일시 중지했다가 재개하면 다시 배포할 파일을 돌려준다")
    void returnsArtifactAfterResume() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());
        updateStatus(campaignId, CampaignStatus.PAUSED);
        updateStatus(campaignId, CampaignStatus.ACTIVE);

        assertThat(getTargetArtifact(campaignId, VEHICLE, NOW).version()).isEqualTo("1.0.1");
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 비활성이면서 대상도 아니면 CAMPAIGN_INACTIVE 를 먼저 응답한다")
    void rejectsInactiveBeforeNotTarget() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());
        updateStatus(campaignId, CampaignStatus.INACTIVE);

        assertRejected(
                campaignId,
                new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-9", "KR", "factory-1", "1.0.0"),
                NOW,
                CampaignErrorCode.CAMPAIGN_INACTIVE);
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 대상 조건이 맞지 않으면 NOT_UPDATE_TARGET")
    void rejectsWhenConditionMismatches() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());

        assertRejected(
                campaignId,
                new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-9", "KR", "factory-1", "1.0.0"),
                NOW,
                CampaignErrorCode.NOT_UPDATE_TARGET);
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 현재 버전이 이미 목표 버전이면 NOT_UPDATE_TARGET")
    void rejectsWhenAlreadyOnTargetVersion() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());

        assertRejected(
                campaignId,
                new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-1", "KR", "factory-1", "1.0.1"),
                NOW,
                CampaignErrorCode.NOT_UPDATE_TARGET);
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 현재 버전이 목표 버전보다 높으면 NOT_UPDATE_TARGET")
    void rejectsWhenAboveTargetVersion() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());

        assertRejected(
                campaignId,
                new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-1", "KR", "factory-1", "1.0.2"),
                NOW,
                CampaignErrorCode.NOT_UPDATE_TARGET);
    }

    @Test
    @DisplayName("캠페인 진행 현황: 후보 중 대상 조건에 맞고 현재 버전이 목표 버전보다 낮은 차량만 센다")
    void countsPendingTargets() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());
        List<TargetVehicleCriteria> candidates = List.of(
                VEHICLE,
                new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-1", "KR", "factory-1", "0.9.0"),
                new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-9", "KR", "factory-1", "1.0.0"),
                new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-1", "KR", "factory-1", "1.0.1"),
                new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-1", "KR", "factory-1", "1.0.2"));

        assertThat(countPendingTargets(campaignId, candidates)).isEqualTo(2);
    }

    @Test
    @DisplayName("캠페인 진행 현황: 비활성이거나 적용 기간이 끝난 캠페인도 대상 조건으로 센다")
    void countsPendingTargetsOfInactiveCampaign() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());
        updateStatus(campaignId, CampaignStatus.INACTIVE);

        assertThat(countPendingTargets(campaignId, List.of(VEHICLE))).isEqualTo(1);
    }

    @Test
    @DisplayName("캠페인 진행 현황: 캠페인이 없으면 CAMPAIGN_NOT_FOUND")
    void rejectsCountingMissingCampaign() {
        assertThatThrownBy(() -> countPendingTargets(Long.MAX_VALUE, List.of(VEHICLE)))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", CampaignErrorCode.CAMPAIGN_NOT_FOUND);
    }

    // 체크인은 차량마다 주기적으로 오는 가장 잦은 요청이라 활성 캠페인 수만큼 쿼리가 늘지 않는지 지킨다 (#155)
    @Test
    @DisplayName("체크인 대상 판정: 활성 캠페인이 모두 조건을 통과해도 캠페인 수만큼 쿼리가 늘지 않는다")
    void doesNotQueryPerCampaignWhenAllMatch() {
        List<Long> campaignIds = registerActiveCampaigns();

        long queries = countQueries(
                () -> assertThat(service.findTargetCampaignId(VEHICLE, NOW)).contains(campaignIds.getLast()));

        // 캠페인 조회 1 + HW 버전 일괄 조회 1 + 지역 일괄 조회 1 + 생산 공장 일괄 조회 1 + Artifact 일괄 조회 1
        assertThat(queries).isEqualTo(5);
    }

    @Test
    @DisplayName("체크인 대상 판정: 활성 캠페인이 모두 HW 조건에서 빠지면 나머지 대상 컬렉션과 Artifact 는 읽지 않는다")
    void doesNotQueryPerCampaignWhenNoneMatches() {
        registerActiveCampaigns();
        TargetVehicleCriteria otherHw =
                new TargetVehicleCriteria(VEHICLE_ID, "model-a", "hw-9", "KR", "factory-1", "1.0.0");

        long queries = countQueries(
                () -> assertThat(service.findTargetCampaignId(otherHw, NOW)).isEmpty());

        // 캠페인 조회 1 + HW 버전 일괄 조회 1
        assertThat(queries).isEqualTo(2);
    }

    @Test
    @DisplayName("체크인 대상 판정: 활성 캠페인이 모두 적용 기간 밖이면 대상 컬렉션을 읽지 않는다")
    void skipsTargetCollectionsOutsidePeriod() {
        registerActiveCampaigns();

        long queries = countQueries(() -> assertThat(service.findTargetCampaignId(VEHICLE, START.minusMillis(1)))
                .isEmpty());

        assertThat(queries).isEqualTo(1);
    }

    @Test
    @DisplayName("매니페스트 대상 확인: 캠페인과 대상 컬렉션을 한 번에 읽고 Artifact 를 한 번 조회한다")
    void readsCampaignWithTargetOnceForManifest() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());

        long queries = countQueries(() -> service.getTargetArtifact(campaignId, VEHICLE, NOW));

        assertThat(queries).isEqualTo(2);
    }

    @Test
    @DisplayName("캠페인 진행 현황: 캠페인과 대상 컬렉션을 한 번에 읽고 Artifact 를 한 번 조회한다")
    void readsCampaignWithTargetOnceForPendingTargets() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());

        long queries = countQueries(() -> assertThat(service.countPendingTargets(campaignId, List.of(VEHICLE)))
                .isEqualTo(1));

        assertThat(queries).isEqualTo(2);
    }

    @Test
    @DisplayName("#190: 카나리 비율 방식은 버킷이 현재 단계(1%) 경계 안인 차량만 체크인 대상이다")
    void targetsOnlyVehiclesWithinCurrentStage() {
        Long campaignId = registerCanary(RolloutPolicyFixture.ratio(), NO_VEHICLES);

        assertThat(findTarget(vehicleOf(vehicleIdInBucket(campaignId, 0, ONE_PERCENT), "KR")))
                .contains(campaignId);
        assertThat(findTarget(vehicleOf(vehicleIdInBucket(campaignId, ONE_PERCENT, RolloutBucket.SIZE), "KR")))
                .isEmpty();
    }

    @Test
    @DisplayName("#190: 다음 단계가 시작되면 새 차량이 포함되고 이전 단계 차량도 그대로 포함된다")
    void keepsIncludedVehiclesAfterNextStage() {
        Long campaignId = registerCanary(RolloutPolicyFixture.ratio(), NO_VEHICLES);
        TargetVehicleCriteria firstStage = vehicleOf(vehicleIdInBucket(campaignId, 0, ONE_PERCENT), "KR");
        TargetVehicleCriteria secondStage = vehicleOf(vehicleIdInBucket(campaignId, ONE_PERCENT, TEN_PERCENT), "KR");
        assertThat(findTarget(secondStage)).isEmpty();

        em.find(Campaign.class, campaignId).getRollout().orElseThrow().startNextStage(NO_VEHICLES, NOW);

        assertThat(findTarget(firstStage)).contains(campaignId);
        assertThat(findTarget(secondStage)).contains(campaignId);
    }

    @Test
    @DisplayName("#190: 우선 방식은 우선 그룹 차량부터 채우고, 우선 그룹을 다 채우기 전에는 나머지 차량을 내려주지 않는다")
    void fillsPriorityGroupBeforeOthers() {
        // 대상 1000대 중 KR 100대, 1단계 1% = 10대 = KR 의 10% (버킷 100,000 미만). 나머지 경계는 0
        Long campaignId = registerCanary(
                RolloutPolicyFixture.prioritizing(RolloutSelectionMethod.REGION_PRIORITY, "KR"),
                new StageAudience(1000, 100));

        assertThat(findTarget(vehicleOf(vehicleIdInBucket(campaignId, ONE_PERCENT, TEN_PERCENT), "KR")))
                .contains(campaignId);
        assertThat(findTarget(vehicleOf(vehicleIdInBucket(campaignId, 0, ONE_PERCENT), "US")))
                .isEmpty();
    }

    @Test
    @DisplayName("#190: 매니페스트는 카나리 현재 단계 밖 차량을 409 NOT_UPDATE_TARGET 으로 거부하고, 안이면 파일을 내준다")
    void rejectsManifestOutsideCurrentStage() {
        Long campaignId = registerCanary(RolloutPolicyFixture.ratio(), NO_VEHICLES);

        assertRejected(
                campaignId,
                vehicleOf(vehicleIdInBucket(campaignId, ONE_PERCENT, RolloutBucket.SIZE), "KR"),
                NOW,
                CampaignErrorCode.NOT_UPDATE_TARGET);
        assertThat(getTargetArtifact(campaignId, vehicleOf(vehicleIdInBucket(campaignId, 0, ONE_PERCENT), "KR"), NOW)
                        .version())
                .isEqualTo("1.0.1");
    }

    // 비율 방식은 경계를 캠페인 행에서 읽으므로 정책 없는 캠페인과 쿼리 수가 같다 (#155)
    @Test
    @DisplayName("#190: 체크인 대상 판정: 카나리 비율 방식은 쿼리를 더하지 않는다")
    void addsNoQueryForRatioCanary() {
        Long campaignId = registerCanary(RolloutPolicyFixture.ratio(), NO_VEHICLES);
        TargetVehicleCriteria included = vehicleOf(vehicleIdInBucket(campaignId, 0, ONE_PERCENT), "KR");

        long queries = countQueries(
                () -> assertThat(service.findTargetCampaignId(included, NOW)).contains(campaignId));

        // 캠페인 조회 1 + HW 버전·지역·생산 공장 일괄 조회 3 + Artifact 일괄 조회 1. 정책 없는 캠페인과 같다
        assertThat(queries).isEqualTo(5);
    }

    @Test
    @DisplayName("#190: 체크인 대상 판정: 카나리 우선 방식은 우선 값 일괄 조회 하나만 더한다")
    void addsOneQueryForPriorityCanary() {
        Long campaignId = registerCanary(
                RolloutPolicyFixture.prioritizing(RolloutSelectionMethod.REGION_PRIORITY, "KR"),
                new StageAudience(1000, 100));
        TargetVehicleCriteria included = vehicleOf(vehicleIdInBucket(campaignId, 0, ONE_PERCENT), "KR");

        long queries = countQueries(
                () -> assertThat(service.findTargetCampaignId(included, NOW)).contains(campaignId));

        // 비율 방식(5) + 우선 값 일괄 조회 1. 집계 쿼리는 없다
        assertThat(queries).isEqualTo(6);
    }

    @Test
    @DisplayName("#190: 매니페스트 대상 확인: 카나리 비율 방식은 쿼리를 더하지 않는다")
    void addsNoQueryForRatioCanaryManifest() {
        Long campaignId = registerCanary(RolloutPolicyFixture.ratio(), NO_VEHICLES);
        TargetVehicleCriteria included = vehicleOf(vehicleIdInBucket(campaignId, 0, ONE_PERCENT), "KR");

        long queries = countQueries(() -> service.getTargetArtifact(campaignId, included, NOW));

        assertThat(queries).isEqualTo(2);
    }

    // 영속성 컨텍스트에 남은 캠페인이 아니라 실제 요청처럼 DB 에서 다시 읽을 때의 쿼리를 세도록 쓰기를 내보내고 비운 뒤 센다
    @Test
    @DisplayName("#192: 카나리 정책이 없는 캠페인은 단계별 진행 현황이 없다")
    void hasNoRolloutProgressWithoutPolicy() {
        Long campaignId = register("1.0.1", VersionRange.unbounded());

        assertThat(getRolloutProgress(campaignId, List.of(), List.of(VEHICLE))).isEmpty();
    }

    @Test
    @DisplayName("#192: 차량을 처음 포함된 단계에 세고, 현재 단계 밖 진행 전 차량은 대기로 센다. 수동 승격은 마지막 변경 사유로 보인다")
    void countsVehiclesByFirstIncludingStage() {
        // 비율 [1, 10, 100] 의 2단계: 1단계 버킷 1% 미만, 2단계 10% 미만
        Long campaignId = registerCanary(RolloutPolicyFixture.ratio(), NO_VEHICLES);
        em.find(Campaign.class, campaignId).promote(NO_VEHICLES, NOW);
        List<String> firstStage = vehicleIdsInBucket(campaignId, 0, ONE_PERCENT, 2);
        List<String> secondStage = vehicleIdsInBucket(campaignId, ONE_PERCENT, TEN_PERCENT, 3);
        List<String> outside = vehicleIdsInBucket(campaignId, TEN_PERCENT, RolloutBucket.SIZE, 2);
        List<ReportedVehicleCommand> reported = List.of(
                new ReportedVehicleCommand(firstStage.get(0), "KR", "factory-1", true),
                new ReportedVehicleCommand(secondStage.get(0), "KR", "factory-1", false),
                new ReportedVehicleCommand(outside.get(0), "KR", "factory-1", true));
        List<TargetVehicleCriteria> unreported = List.of(
                vehicleOf(firstStage.get(1), "KR"),
                vehicleOf(secondStage.get(1), "KR"),
                // 이미 목표 버전이면 진행 중이 아니다
                new TargetVehicleCriteria(secondStage.get(2), "model-a", "hw-1", "KR", "factory-1", "1.0.1"),
                vehicleOf(outside.get(1), "KR"));

        CampaignRolloutProgress progress =
                getRolloutProgress(campaignId, reported, unreported).orElseThrow();

        assertThat(progress.status()).isEqualTo("ACTIVE");
        assertThat(progress.currentStage()).isEqualTo(2);
        assertThat(progress.stageStartedAt()).isEqualTo(NOW);
        assertThat(progress.stages())
                .containsExactly(new StageProgress(1, 1, 1, 0, 1), new StageProgress(2, 10, 0, 1, 1));
        assertThat(progress.waiting()).isEqualTo(1);
        assertThat(progress.autoPromotion()).isNull();
        assertThat(progress.lastChange()).isEqualTo(new CampaignChangeDetail("PROMOTED", "MANUAL", NOW, null, null));
    }

    @Test
    @DisplayName("#192: 상태를 바꾼 적 없는 카나리 캠페인은 마지막 변경 사유가 없다")
    void hasNoLastChangeBeforeAnyChange() {
        Long campaignId = registerCanary(RolloutPolicyFixture.ratio(), NO_VEHICLES);

        assertThat(getRolloutProgress(campaignId, List.of(), List.of())
                        .orElseThrow()
                        .lastChange())
                .isNull();
    }

    @Test
    @DisplayName("#192: 승격 때 남긴 직전 단계 경계를 다시 읽어 지금 대상 수와 상관없이 직전 단계 차량을 가른다")
    void judgesPreviousStageWithStoredCutoffs() {
        // [1, 10, 100], 1000대 중 KR 100대: 1단계 KR 경계 100,000, 나머지 0
        Long campaignId = registerCanary(
                RolloutPolicyFixture.prioritizing(RolloutSelectionMethod.REGION_PRIORITY, "KR"),
                new StageAudience(1000, 100));
        em.find(Campaign.class, campaignId)
                .getRollout()
                .orElseThrow()
                .startNextStage(new StageAudience(1000, 100), NOW);
        // 저장된 차량이 없어 지금 대상 수로 다시 계산하면 1단계는 비율 1%(버킷 10,000 미만)라 이 차량을 2단계로 센다
        String firstStage = vehicleIdInBucket(campaignId, ONE_PERCENT, TEN_PERCENT);

        CampaignRolloutProgress progress = getRolloutProgress(
                        campaignId, List.of(new ReportedVehicleCommand(firstStage, "KR", "factory-1", true)), List.of())
                .orElseThrow();

        assertThat(progress.stages())
                .containsExactly(new StageProgress(1, 1, 1, 0, 0), new StageProgress(2, 10, 0, 0, 0));
    }

    @Test
    @DisplayName("#192: 자동 승격이면 현재 단계에 새로 포함된 차량의 결과로 충족 정도를 계산한다")
    void calculatesAutoPromotionProgressOfCurrentStage() {
        // 성공률 50% 이상, 보고 2건 이상, 단계 시작 뒤 60분
        Long campaignId =
                registerCanary(RolloutPolicyFixture.autoPromoting(new AutoPromotionCondition(50, 2, 60)), NO_VEHICLES);
        String firstStage = vehicleIdInBucket(campaignId, 0, ONE_PERCENT);

        CampaignRolloutProgress progress = getRolloutProgress(
                        campaignId, List.of(new ReportedVehicleCommand(firstStage, "KR", "factory-1", true)), List.of())
                .orElseThrow();

        assertThat(progress.autoPromotion())
                .isEqualTo(new AutoPromotionProgressDetail(100.0, 50, true, 1, 2, false, 60, 60, true, false));
    }

    @Test
    @DisplayName("#192: 단계별 진행 현황을 물은 캠페인이 없으면 CAMPAIGN_NOT_FOUND")
    void rejectsRolloutProgressOfMissingCampaign() {
        assertThatThrownBy(() -> getRolloutProgress(Long.MAX_VALUE, List.of(), List.of()))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", CampaignErrorCode.CAMPAIGN_NOT_FOUND);
    }

    private Optional<CampaignRolloutProgress> getRolloutProgress(
            Long campaignId, List<ReportedVehicleCommand> reported, List<TargetVehicleCriteria> unreported) {
        em.flush();
        em.clear();
        return service.getRolloutProgress(campaignId, reported, unreported, NOW);
    }

    private long countQueries(Runnable action) {
        em.flush();
        em.clear();
        return new QueryCounter(entityManagerFactory).count(action);
    }

    // 목표 버전이 1.0.1 부터 차례로 높아지므로 마지막 캠페인이 대상으로 뽑힌다
    private List<Long> registerActiveCampaigns() {
        return IntStream.rangeClosed(1, ACTIVE_CAMPAIGNS)
                .mapToObj(patch -> register("1.0." + patch, VersionRange.unbounded()))
                .toList();
    }

    private long countPendingTargets(Long campaignId, List<TargetVehicleCriteria> candidates) {
        em.flush();
        em.clear();
        return service.countPendingTargets(campaignId, candidates);
    }

    // 지연 로딩하는 대상 컬렉션까지 DB 에서 다시 읽은 캠페인으로 판정하도록 영속성 컨텍스트를 비운다
    private Optional<Long> findTarget(TargetVehicleCriteria vehicle) {
        em.flush();
        em.clear();
        return service.findTargetCampaignId(vehicle, NOW);
    }

    private ArtifactSummary getTargetArtifact(Long campaignId, TargetVehicleCriteria vehicle, Instant now) {
        em.flush();
        em.clear();
        return service.getTargetArtifact(campaignId, vehicle, now);
    }

    private void assertRejected(
            Long campaignId, TargetVehicleCriteria vehicle, Instant now, CampaignErrorCode errorCode) {
        assertThatThrownBy(() -> getTargetArtifact(campaignId, vehicle, now))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", errorCode);
    }

    private void updateStatus(Long campaignId, CampaignStatus status) {
        em.find(Campaign.class, campaignId).changeStatus(status, NOW);
        em.flush();
    }

    private void revoke(Long artifactId) {
        em.find(Artifact.class, artifactId).revoke(new ArtifactRevocation(NOW, "부팅 실패"));
        em.flush();
    }

    private Long register(String targetVersion, VersionRange range) {
        return register(saveArtifact(targetVersion), range);
    }

    private Long register(Long artifactId, VersionRange range) {
        CampaignTarget target = new CampaignTarget("model-a", Set.of("hw-1"), Set.of("KR"), Set.of("factory-1"));
        Campaign campaign =
                new Campaign(new CampaignName("campaign"), artifactId, new CampaignCondition(target, range, PERIOD));
        return campaignRepository.save(campaign).getId();
    }

    // 지역·생산 공장은 전체라 우선 그룹 밖 차량(US)도 대상 조건을 통과한다
    private Long registerCanary(RolloutPolicy policy, StageAudience firstStageAudience) {
        CampaignTarget target = new CampaignTarget("model-a", Set.of("hw-1"), Set.of(), Set.of());
        Campaign campaign = new Campaign(
                new CampaignName("canary"),
                saveArtifact("1.0.1"),
                new CampaignCondition(target, VersionRange.unbounded(), PERIOD),
                policy,
                firstStageAudience,
                START);
        return campaignRepository.save(campaign).getId();
    }

    // 이 캠페인에서 버킷이 [from, to) 에 드는 차량 식별자를 찾는다. 해시라 구간 폭에 비례하는 횟수 안에 나온다
    private static String vehicleIdInBucket(Long campaignId, int from, int to) {
        return vehicleIdsInBucket(campaignId, from, to, 1).getFirst();
    }

    private static List<String> vehicleIdsInBucket(Long campaignId, int from, int to, int count) {
        return IntStream.iterate(0, i -> i + 1)
                .mapToObj("vehicle-%d"::formatted)
                .filter(externalId -> {
                    int bucket = RolloutBucket.of(campaignId, externalId).value();
                    return bucket >= from && bucket < to;
                })
                .limit(count)
                .toList();
    }

    private static TargetVehicleCriteria vehicleOf(String externalId, String region) {
        return new TargetVehicleCriteria(externalId, "model-a", "hw-1", region, "factory-1", "1.0.0");
    }

    private Long saveArtifact(String version) {
        ArtifactRelease release = new ArtifactRelease("model-a", version);
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        em.persist(artifact);
        return artifact.getId();
    }
}
