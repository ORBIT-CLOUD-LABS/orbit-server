package com.orbit.server.domain.campaign.repository;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.QueryCounter;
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
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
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
class CampaignRepositoryTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final CampaignPeriod PERIOD = new CampaignPeriod(START, START.plus(Duration.ofDays(1)));

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private EntityManager em;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Long artifactId;

    @BeforeEach
    void setUp() {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.0.1");
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        em.persist(artifact);
        artifactId = artifact.getId();
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 차종으로 활성 캠페인만 조회하고 일시 중지·비활성 캠페인은 뺀다")
    void findsActiveCampaignsByModel() {
        Campaign active = campaignRepository.save(campaignOf("model-a"));
        Campaign paused = campaignRepository.save(campaignOf("model-a"));
        Campaign inactive = campaignRepository.save(campaignOf("model-a"));
        campaignRepository.save(campaignOf("model-b"));
        paused.changeStatus(CampaignStatus.PAUSED, START);
        inactive.changeStatus(CampaignStatus.INACTIVE, START);
        // 상태 CHECK 제약이 PAUSED 를 받는지도 확인하도록 DB 에 쓰고 다시 읽는다
        em.flush();
        em.clear();

        List<Campaign> found = campaignRepository.findAllActiveByModel("model-a");

        assertThat(found).extracting(Campaign::getId).containsExactly(active.getId());
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 중복 판정 후보로 차종의 활성·일시 중지 캠페인을 조회하고 비활성 캠페인은 뺀다")
    void findsInProgressCampaignsByModel() {
        Campaign active = campaignRepository.save(campaignOf("model-a"));
        Campaign paused = campaignRepository.save(campaignOf("model-a"));
        Campaign inactive = campaignRepository.save(campaignOf("model-a"));
        campaignRepository.save(campaignOf("model-b"));
        paused.changeStatus(CampaignStatus.PAUSED, START);
        inactive.changeStatus(CampaignStatus.INACTIVE, START);
        em.flush();
        em.clear();

        List<Campaign> found = campaignRepository.findAllInProgressByModel("model-a");

        assertThat(found).extracting(Campaign::getId).containsExactlyInAnyOrder(active.getId(), paused.getId());
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: DB 에서 읽은 진행 중 캠페인과도 대상 조건을 비교해 중복을 판정한다")
    void judgesDuplicateAgainstReloadedCampaign() {
        campaignRepository.save(campaignOf("model-a"));
        em.flush();
        em.clear();

        Campaign reloaded =
                campaignRepository.findAllInProgressByModel("model-a").getFirst();

        assertThat(campaignOf("model-a").duplicates(reloaded)).isTrue();
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 중복 판정은 진행 중 캠페인 수와 상관없이 대상 컬렉션을 컬렉션마다 한 번에 읽는다")
    void countsQueriesOfDuplicateCheck() {
        int inProgressCampaigns = 5;
        IntStream.range(0, inProgressCampaigns).forEach(i -> campaignRepository.save(campaignOf("model-a")));
        em.flush();
        em.clear();
        // 생산 공장만 달라 진행 중 캠페인마다 대상 컬렉션을 모두 비교하고도 중복이 아니다
        Campaign candidate = campaignOf("model-a", Set.of("factory-2"));

        long queries = new QueryCounter(entityManagerFactory)
                .count(() -> assertThat(campaignRepository.findAllInProgressByModel("model-a").stream()
                                .anyMatch(candidate::duplicates))
                        .isFalse());

        // 캠페인 조회 1 + HW 버전 일괄 조회 1 + 지역 일괄 조회 1 + 생산 공장 일괄 조회 1
        assertThat(queries).isEqualTo(4);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 대상 생산 공장을 저장하고 단건 조회에서 함께 읽는다")
    void readsFactoriesWithTarget() {
        Campaign saved = campaignRepository.save(campaignOf("model-a", Set.of("factory-1", "factory-2")));
        em.flush();
        em.clear();

        long queries = new QueryCounter(entityManagerFactory)
                .count(() -> assertThat(campaignRepository
                                .findWithTargetById(saved.getId())
                                .orElseThrow()
                                .getCondition()
                                .getTarget()
                                .getFactories())
                        .containsExactlyInAnyOrder("factory-1", "factory-2"));

        assertThat(queries).isEqualTo(1);
    }

    @Test
    @DisplayName("#209: 활성 캠페인이 쓰는 파일 ID 만 중복 없이 조회하고, 일시 중지·비활성 캠페인만 쓰는 파일은 뺀다")
    void findsArtifactIdsOfActiveCampaigns() {
        Long pausedOnlyArtifactId = persistArtifact("1.0.2");
        Long inactiveOnlyArtifactId = persistArtifact("1.0.3");
        campaignRepository.save(campaignOf("model-a"));
        campaignRepository.save(campaignOf("model-b"));
        campaignRepository.save(campaignOf("model-a")).changeStatus(CampaignStatus.PAUSED, START);
        campaignRepository.save(campaignOf("model-a", pausedOnlyArtifactId)).changeStatus(CampaignStatus.PAUSED, START);
        campaignRepository
                .save(campaignOf("model-a", inactiveOnlyArtifactId))
                .changeStatus(CampaignStatus.INACTIVE, START);
        em.flush();
        em.clear();

        List<Long> found = campaignRepository.findActiveArtifactIds();

        assertThat(found).containsExactly(artifactId);
    }

    @Test
    @DisplayName("#209: 캠페인이 없으면 마지막 변경 시각이 없다")
    void findsNoLatestChangeWithoutCampaigns() {
        assertThat(campaignRepository.findLatestChangedAt()).isEmpty();
    }

    @Test
    @DisplayName("#209: 상태를 바꾼 적 없는 캠페인은 등록 시각을 마지막 변경 시각으로 본다")
    void findsCreatedAtAsLatestChange() {
        Long campaignId = campaignRepository.save(campaignOf("model-a")).getId();
        em.flush();
        em.clear();
        Instant createdAt =
                campaignRepository.findById(campaignId).orElseThrow().getCreatedAt();

        assertThat(campaignRepository.findLatestChangedAt()).contains(createdAt);
    }

    @Test
    @DisplayName("#209: 상태를 바꾼 캠페인은 그 시각을 마지막 변경 시각으로 본다")
    void findsStatusChangeAsLatestChange() {
        // DB 가 채우는 등록 시각보다 늦도록 미래 시각으로 바꾼다
        Instant changedAt = Instant.now().plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.MILLIS);
        campaignRepository.save(campaignOf("model-a"));
        campaignRepository.save(campaignOf("model-a")).changeStatus(CampaignStatus.PAUSED, changedAt);
        em.flush();
        em.clear();

        assertThat(campaignRepository.findLatestChangedAt()).contains(changedAt);
    }

    @Test
    @DisplayName("#209: 변경 시각이 등록 시각보다 일러도 마지막 변경 시각이 등록 시각 아래로 내려가지 않는다")
    void keepsCreatedAtWhenChangedEarlier() {
        // 앱 시계가 DB 시계보다 늦은 경우: 등록(DB 시계) 뒤 상태 변경(앱 시계)이 과거 시각으로 남는다
        Campaign campaign = campaignRepository.save(campaignOf("model-a"));
        em.flush();
        em.refresh(campaign);
        campaign.changeStatus(CampaignStatus.PAUSED, START);
        em.flush();

        assertThat(campaignRepository.findLatestChangedAt()).contains(campaign.getCreatedAt());
    }

    private Long persistArtifact(String version) {
        ArtifactRelease release = new ArtifactRelease("model-a", version);
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        em.persist(artifact);
        return artifact.getId();
    }

    private Campaign campaignOf(String model) {
        return campaignOf(model, Set.of("factory-1"));
    }

    private Campaign campaignOf(String model, Long targetArtifactId) {
        CampaignTarget target = new CampaignTarget(model, Set.of("hw-1"), Set.of("KR"), Set.of("factory-1"));
        CampaignCondition condition = new CampaignCondition(target, VersionRange.unbounded(), PERIOD);
        return new Campaign(new CampaignName("campaign"), targetArtifactId, condition);
    }

    private Campaign campaignOf(String model, Set<String> factories) {
        CampaignTarget target = new CampaignTarget(model, Set.of("hw-1", "hw-2"), Set.of("KR"), factories);
        CampaignCondition condition = new CampaignCondition(target, VersionRange.unbounded(), PERIOD);
        return new Campaign(new CampaignName("campaign"), artifactId, condition);
    }
}
