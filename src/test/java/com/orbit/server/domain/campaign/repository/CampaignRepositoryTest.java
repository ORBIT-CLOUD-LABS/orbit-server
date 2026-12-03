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
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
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
    @DisplayName("CAMPAIGN-POL-001: 차종으로 활성 캠페인만 조회한다")
    void findsActiveCampaignsByModel() {
        Campaign active = campaignRepository.save(campaignOf("model-a"));
        Campaign inactive = campaignRepository.save(campaignOf("model-a"));
        campaignRepository.save(campaignOf("model-b"));
        deactivate(inactive);

        List<Campaign> found = campaignRepository.findAllActiveByModel("model-a");

        assertThat(found).extracting(Campaign::getId).containsExactly(active.getId());
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: DB 에서 읽은 활성 캠페인과도 대상 조건을 비교해 중복을 판정한다")
    void judgesDuplicateAgainstReloadedCampaign() {
        campaignRepository.save(campaignOf("model-a"));
        em.flush();
        em.clear();

        Campaign reloaded = campaignRepository.findAllActiveByModel("model-a").getFirst();

        assertThat(campaignOf("model-a").duplicates(reloaded)).isTrue();
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 중복 판정은 활성 캠페인 수와 상관없이 HW 버전·지역을 컬렉션마다 한 번에 읽는다")
    void countsQueriesOfDuplicateCheck() {
        int activeCampaigns = 5;
        IntStream.range(0, activeCampaigns).forEach(i -> campaignRepository.save(campaignOf("model-a")));
        em.flush();
        em.clear();
        // 지역만 달라 활성 캠페인마다 HW 버전·지역을 모두 비교하고도 중복이 아니다
        Campaign candidate = campaignOf("model-a", Set.of("US"));

        long queries = new QueryCounter(entityManagerFactory)
                .count(() -> assertThat(campaignRepository.findAllActiveByModel("model-a").stream()
                                .anyMatch(candidate::duplicates))
                        .isFalse());

        // 캠페인 조회 1 + HW 버전 일괄 조회 1 + 지역 일괄 조회 1
        assertThat(queries).isEqualTo(3);
    }

    private Campaign campaignOf(String model) {
        return campaignOf(model, Set.of("KR"));
    }

    private Campaign campaignOf(String model, Set<String> regions) {
        CampaignTarget target = new CampaignTarget(model, Set.of("hw-1", "hw-2"), regions);
        CampaignCondition condition = new CampaignCondition(target, VersionRange.unbounded(), PERIOD);
        return new Campaign(new CampaignName("campaign"), artifactId, condition);
    }

    // 비활성화 기능은 아직 없으므로 DB 상태만 바꾼다
    private void deactivate(Campaign campaign) {
        em.flush();
        em.createNativeQuery("UPDATE campaign SET status = 'INACTIVE' WHERE id = :id")
                .setParameter("id", campaign.getId())
                .executeUpdate();
        em.clear();
    }
}
