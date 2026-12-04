package com.orbit.server.domain.campaign.repository;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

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
import com.orbit.server.domain.campaign.dto.condition.CampaignFilter;
import com.orbit.server.domain.campaign.dto.projection.CampaignSummary;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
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
class CampaignRepositorySummaryTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant END = START.plus(Duration.ofDays(1));

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private EntityManager em;

    private Long artifactId;

    private Campaign activeA;
    private Campaign inactiveA;
    private Campaign activeB;
    private Campaign inactiveB;

    @BeforeEach
    void setUp() {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.0.1");
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        em.persist(artifact);
        artifactId = artifact.getId();

        activeA = campaignRepository.save(campaignOf("model-a"));
        inactiveA = campaignRepository.save(campaignOf("model-a"));
        activeB = campaignRepository.save(campaignOf("model-b"));
        inactiveB = campaignRepository.save(campaignOf("model-b"));
        inactiveA.changeStatus(CampaignStatus.INACTIVE, START);
        inactiveB.changeStatus(CampaignStatus.INACTIVE, START);
        em.flush();
        em.clear();
    }

    // 보조 API(제안)라 요구사항 ID 가 없다
    @Test
    @DisplayName("캠페인 목록: 필터가 없으면 전체 캠페인을 최근 등록한 순서로 조회한다")
    void findAllWithoutFilter() {
        List<CampaignSummary> summaries = campaignRepository.findAllSummaries(new CampaignFilter(null, null));

        assertThat(summaries)
                .extracting(CampaignSummary::campaignId)
                .containsExactly(inactiveB.getId(), activeB.getId(), inactiveA.getId(), activeA.getId());
    }

    @Test
    @DisplayName("캠페인 목록: 상태로만 필터링하면 그 상태의 캠페인만 조회한다")
    void findAllByStatus() {
        List<CampaignSummary> summaries =
                campaignRepository.findAllSummaries(new CampaignFilter(CampaignStatus.INACTIVE, null));

        assertThat(summaries)
                .extracting(CampaignSummary::campaignId)
                .containsExactly(inactiveB.getId(), inactiveA.getId());
    }

    @Test
    @DisplayName("캠페인 목록: 일시 중지 상태로 필터링하면 일시 중지한 캠페인만 조회한다")
    void findAllByPausedStatus() {
        Campaign paused = campaignRepository.save(campaignOf("model-a"));
        paused.changeStatus(CampaignStatus.PAUSED, START);
        em.flush();
        em.clear();

        List<CampaignSummary> summaries =
                campaignRepository.findAllSummaries(new CampaignFilter(CampaignStatus.PAUSED, null));

        assertThat(summaries)
                .extracting(CampaignSummary::campaignId, CampaignSummary::status)
                .containsExactly(tuple(paused.getId(), CampaignStatus.PAUSED));
    }

    @Test
    @DisplayName("캠페인 목록: 차종으로만 필터링하면 그 차종의 캠페인만 조회한다")
    void findAllByModel() {
        List<CampaignSummary> summaries = campaignRepository.findAllSummaries(new CampaignFilter(null, "model-a"));

        assertThat(summaries)
                .extracting(CampaignSummary::campaignId)
                .containsExactly(inactiveA.getId(), activeA.getId());
    }

    @Test
    @DisplayName("캠페인 목록: 상태와 차종으로 함께 필터링하면 둘 다 맞는 캠페인만 조회한다")
    void findAllByStatusAndModel() {
        List<CampaignSummary> summaries =
                campaignRepository.findAllSummaries(new CampaignFilter(CampaignStatus.ACTIVE, "model-b"));

        assertThat(summaries).extracting(CampaignSummary::campaignId).containsExactly(activeB.getId());
    }

    @Test
    @DisplayName("캠페인 목록: 필터에 맞는 캠페인이 없으면 빈 목록을 조회한다")
    void emptyWhenNoMatch() {
        assertThat(campaignRepository.findAllSummaries(new CampaignFilter(null, "model-c")))
                .isEmpty();
    }

    @Test
    @DisplayName("캠페인 목록: 조회 결과에 캠페인 정보와 등록 시각을 담는다")
    void summaryContainsCampaignInfo() {
        CampaignSummary summary = campaignRepository
                .findAllSummaries(new CampaignFilter(CampaignStatus.ACTIVE, "model-a"))
                .getFirst();

        assertThat(summary)
                .usingRecursiveComparison()
                .ignoringFields("createdAt")
                .isEqualTo(new CampaignSummary(
                        activeA.getId(), artifactId, "campaign", "model-a", CampaignStatus.ACTIVE, START, END, null));
        assertThat(summary.createdAt()).isNotNull();
    }

    private Campaign campaignOf(String model) {
        CampaignTarget target = new CampaignTarget(model, Set.of("hw-1"), Set.of("KR"), Set.of());
        CampaignCondition condition =
                new CampaignCondition(target, VersionRange.unbounded(), new CampaignPeriod(START, END));
        return new Campaign(new CampaignName("campaign"), artifactId, condition);
    }
}
