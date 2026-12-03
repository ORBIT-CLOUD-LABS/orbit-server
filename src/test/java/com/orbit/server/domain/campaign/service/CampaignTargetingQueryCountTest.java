package com.orbit.server.domain.campaign.service;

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
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/**
 * 체크인·매니페스트·진행 현황의 캠페인 대상 판정이 DB 에 보내는 SQL 수. 체크인은 차량마다 주기적으로 오는 가장 잦은 요청이라 활성 캠페인
 * 수만큼 쿼리가 늘지 않는지 지킨다. (#155)
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class CampaignTargetingQueryCountTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant NOW = START.plus(Duration.ofHours(1));
    private static final CampaignPeriod PERIOD = new CampaignPeriod(START, START.plus(Duration.ofDays(1)));
    private static final TargetVehicleCriteria VEHICLE = new TargetVehicleCriteria("model-a", "hw-1", "KR", "1.0.0");
    private static final int ACTIVE_CAMPAIGNS = 5;

    @Autowired
    private CampaignTargetingService service;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private EntityManager em;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private QueryCounter queryCounter;

    @BeforeEach
    void setUp() {
        queryCounter = new QueryCounter(entityManagerFactory);
    }

    @Test
    @DisplayName("체크인 대상 판정: 활성 캠페인이 모두 조건을 통과해도 캠페인 수만큼 쿼리가 늘지 않는다")
    void countsQueriesWhenAllCampaignsMatch() {
        List<Long> campaignIds = registerActiveCampaigns();
        AtomicReference<Long> target = new AtomicReference<>();

        long queries = countQueries(
                () -> target.set(service.findTargetCampaignId(VEHICLE, NOW).orElseThrow()));

        assertThat(target.get()).isEqualTo(campaignIds.getLast());
        // 캠페인 조회 1 + HW 버전 일괄 조회 1 + 지역 일괄 조회 1 + Artifact 일괄 조회 1
        assertThat(queries).isEqualTo(4);
    }

    @Test
    @DisplayName("체크인 대상 판정: 활성 캠페인이 모두 HW 조건에서 빠지면 지역과 Artifact 는 읽지 않는다")
    void countsQueriesWhenNoCampaignMatches() {
        registerActiveCampaigns();
        TargetVehicleCriteria otherHw = new TargetVehicleCriteria("model-a", "hw-9", "KR", "1.0.0");

        long queries = countQueries(
                () -> assertThat(service.findTargetCampaignId(otherHw, NOW)).isEmpty());

        // 캠페인 조회 1 + HW 버전 일괄 조회 1
        assertThat(queries).isEqualTo(2);
    }

    @Test
    @DisplayName("매니페스트 대상 확인: 캠페인과 HW 버전·지역을 한 번에 읽고 Artifact 를 한 번 조회한다")
    void countsQueriesOfManifestTargeting() {
        Long campaignId = register(saveArtifact("1.0.1"));

        long queries = countQueries(() -> service.getTargetArtifact(campaignId, VEHICLE, NOW));

        assertThat(queries).isEqualTo(2);
    }

    @Test
    @DisplayName("캠페인 진행 현황: 캠페인과 HW 버전·지역을 한 번에 읽고 Artifact 를 한 번 조회한다")
    void countsQueriesOfPendingTargets() {
        Long campaignId = register(saveArtifact("1.0.1"));

        long queries = countQueries(() -> assertThat(service.countPendingTargets(campaignId, List.of(VEHICLE)))
                .isEqualTo(1));

        assertThat(queries).isEqualTo(2);
    }

    // 영속성 컨텍스트에 남은 캠페인이 아니라 실제 요청처럼 DB 에서 다시 읽을 때의 쿼리를 세도록 쓰기를 내보내고 비운 뒤 센다
    private long countQueries(Runnable action) {
        em.flush();
        em.clear();
        return queryCounter.count(action);
    }

    // 목표 버전이 1.0.1 부터 차례로 높아지므로 마지막 캠페인이 대상으로 뽑힌다
    private List<Long> registerActiveCampaigns() {
        return IntStream.rangeClosed(1, ACTIVE_CAMPAIGNS)
                .mapToObj(patch -> register(saveArtifact("1.0." + patch)))
                .toList();
    }

    private Long register(Long artifactId) {
        CampaignTarget target = new CampaignTarget("model-a", Set.of("hw-1"), Set.of("KR"));
        CampaignCondition condition = new CampaignCondition(target, VersionRange.unbounded(), PERIOD);
        return campaignRepository
                .save(new Campaign(new CampaignName("campaign"), artifactId, condition))
                .getId();
    }

    private Long saveArtifact(String version) {
        ArtifactRelease release = new ArtifactRelease("model-a", version);
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        em.persist(artifact);
        return artifact.getId();
    }
}
