package com.orbit.server.domain.campaign.service;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.QueryCounter;
import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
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

    // 영속성 컨텍스트에 남은 캠페인이 아니라 실제 요청처럼 DB 에서 다시 읽을 때의 쿼리를 세도록 쓰기를 내보내고 비운 뒤 센다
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
        em.find(Campaign.class, campaignId).changeStatus(status);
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

    private Long saveArtifact(String version) {
        ArtifactRelease release = new ArtifactRelease("model-a", version);
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        em.persist(artifact);
        return artifact.getId();
    }
}
