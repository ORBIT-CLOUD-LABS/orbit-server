package com.orbit.server.domain.campaign.domain;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class CampaignConditionPersistenceTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final CampaignPeriod PERIOD = new CampaignPeriod(START, START.plus(Duration.ofDays(1)));

    @Autowired
    private EntityManager em;

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 버전 범위 제한이 없는 캠페인을 다시 조회해도 제한 없는 범위로 복원한다")
    void restoresUnboundedVersionRangeAfterReload() {
        Long campaignId = persistCampaign(VersionRange.unbounded());
        em.clear();

        Campaign found = em.find(Campaign.class, campaignId);

        CampaignCondition condition = (CampaignCondition) ReflectionTestUtils.getField(found, "condition");
        assertThat(condition.getCurrentVersionRange()).isEqualTo(VersionRange.unbounded());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 적용 기간은 JVM 시간대와 무관하게 UTC 로 저장하고 같은 시각으로 복원한다")
    void storesPeriodInUtc() {
        Long campaignId = persistCampaign(VersionRange.unbounded());
        em.clear();

        Object storedStartAt = em.createNativeQuery("SELECT CAST(start_at AS CHAR) FROM campaign WHERE id = :id")
                .setParameter("id", campaignId)
                .getSingleResult();
        Campaign found = em.find(Campaign.class, campaignId);

        assertThat(storedStartAt).isEqualTo("2026-10-01 00:00:00.000");
        CampaignCondition condition = (CampaignCondition) ReflectionTestUtils.getField(found, "condition");
        assertThat(ReflectionTestUtils.getField(condition, "period")).isEqualTo(PERIOD);
    }

    // 도메인은 대상 값을 정확히 비교하므로(CampaignTarget.includes) DB 도 이 값들을 서로 다른 값으로 저장해야 한다 (#184)
    @ParameterizedTest(name = "{0} 와 {1}")
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {"KR | kr", "e | é", "KR | \"KR \""})
    @DisplayName("CAMPAIGN-REQ-001(#184): 대소문자·악센트·끝 공백만 다른 대상 값은 서로 다른 값으로 저장한다")
    void storesExactlyDistinctTargetValues(String value, String other) {
        Set<String> values = Set.of(value, other);
        Long campaignId =
                persistCampaign(new CampaignTarget("model-a", values, values, values), VersionRange.unbounded());
        em.clear();

        Campaign found = em.find(Campaign.class, campaignId);

        CampaignTarget target = ((CampaignCondition) ReflectionTestUtils.getField(found, "condition")).getTarget();
        assertThat(target.getHwVersions()).containsExactlyInAnyOrder(value, other);
        assertThat(target.getRegions()).containsExactlyInAnyOrder(value, other);
        assertThat(target.getFactories()).containsExactlyInAnyOrder(value, other);
    }

    private Long persistCampaign(VersionRange versionRange) {
        return persistCampaign(new CampaignTarget("model-a", null, null, null), versionRange);
    }

    private Long persistCampaign(CampaignTarget target, VersionRange versionRange) {
        Artifact artifact = new Artifact(
                new ArtifactRelease("model-a", "1.0.0"),
                new ArtifactFile("a".repeat(64), 1, "/firmware/model-a/1.0.0/firmware.bin"),
                SIGNATURE);
        em.persist(artifact);
        CampaignCondition condition = new CampaignCondition(target, versionRange, PERIOD);
        Campaign campaign = new Campaign(new CampaignName("campaign"), artifact.getId(), condition);
        em.persist(campaign);
        em.flush();
        return campaign.getId();
    }
}
