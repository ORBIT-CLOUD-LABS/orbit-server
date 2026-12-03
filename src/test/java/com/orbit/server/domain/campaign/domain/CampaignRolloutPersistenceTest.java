package com.orbit.server.domain.campaign.domain;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicyFixture;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotion;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotionMode;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelection;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelectionMethod;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStages;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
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
class CampaignRolloutPersistenceTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final CampaignPeriod PERIOD = new CampaignPeriod(START, START.plus(Duration.ofDays(1)));

    @Autowired
    private EntityManager em;

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 카나리 정책 없는 캠페인은 다시 조회해도 정책이 없다")
    void restoresCampaignWithoutRollout() {
        Long campaignId = persist(new Campaign(new CampaignName("campaign"), persistArtifact(), conditionOf()));
        em.clear();

        Campaign found = em.find(Campaign.class, campaignId);

        assertThat(found.getRollout()).isEmpty();
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 카나리 정책과 진행 단계를 저장하고 그대로 복원한다")
    void restoresRolloutWithAllParts() {
        RolloutPolicy policy = new RolloutPolicy(
                new RolloutSelection(RolloutSelectionMethod.REGION_PRIORITY, Set.of("KR", "US")),
                new RolloutStages(List.of(5, 30, 100)),
                new RolloutPromotion(RolloutPromotionMode.AUTO, new AutoPromotionCondition(95, 10, 60)),
                new AutoHaltCondition(5, 20));
        Long campaignId =
                persist(new Campaign(new CampaignName("campaign"), persistArtifact(), conditionOf(), policy, START));
        em.clear();

        CampaignRollout rollout =
                em.find(Campaign.class, campaignId).getRollout().orElseThrow();

        RolloutPolicy found = rollout.getPolicy();
        assertThat(found.getSelection().getMethod()).isEqualTo(RolloutSelectionMethod.REGION_PRIORITY);
        assertThat(found.getSelection().getPriorityValues()).containsExactlyInAnyOrder("KR", "US");
        assertThat(found.getStages().getCumulativePercents()).containsExactly(5, 30, 100);
        assertThat(found.getPromotion().getMode()).isEqualTo(RolloutPromotionMode.AUTO);
        assertThat(found.getPromotion().getAutoCondition()).contains(new AutoPromotionCondition(95, 10, 60));
        assertThat(found.getAutoHalt()).contains(new AutoHaltCondition(5, 20));
        assertThat(rollout.getCurrentStage()).isEqualTo(1);
        assertThat(rollout.getStageStartedAt()).isEqualTo(START);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 수동 승격·자동 중단 없는 정책은 자동 조건 없이 복원한다")
    void restoresManualRolloutWithoutOptionalConditions() {
        Long campaignId = persist(new Campaign(
                new CampaignName("campaign"), persistArtifact(), conditionOf(), RolloutPolicyFixture.ratio(), START));
        em.clear();

        RolloutPolicy found =
                em.find(Campaign.class, campaignId).getRollout().orElseThrow().getPolicy();

        assertThat(found.getSelection().getPriorityValues()).isEmpty();
        assertThat(found.getPromotion().getAutoCondition()).isEmpty();
        assertThat(found.getAutoHalt()).isEmpty();
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 대소문자만 다른 우선 값은 서로 다른 값으로 저장한다")
    void storesCaseDistinctPriorityValues() {
        RolloutPolicy policy =
                RolloutPolicyFixture.prioritizing(RolloutSelectionMethod.REGION_PRIORITY, "Seoul", "seoul");
        Long campaignId =
                persist(new Campaign(new CampaignName("campaign"), persistArtifact(), conditionOf(), policy, START));
        em.clear();

        RolloutPolicy found =
                em.find(Campaign.class, campaignId).getRollout().orElseThrow().getPolicy();

        assertThat(found.getSelection().getPriorityValues()).containsExactlyInAnyOrder("Seoul", "seoul");
    }

    // PAD SPACE 정렬 규칙(utf8mb4_bin 등)은 끝 공백만 다른 값을 같은 값으로 봐 PK 중복이 난다 (#184)
    @Test
    @DisplayName("CAMPAIGN-REQ-001(#184): 끝 공백만 다른 우선 값은 서로 다른 값으로 저장한다")
    void storesTrailingSpaceDistinctPriorityValues() {
        RolloutPolicy policy = RolloutPolicyFixture.prioritizing(RolloutSelectionMethod.REGION_PRIORITY, "KR", "KR ");
        Long campaignId =
                persist(new Campaign(new CampaignName("campaign"), persistArtifact(), conditionOf(), policy, START));
        em.clear();

        RolloutPolicy found =
                em.find(Campaign.class, campaignId).getRollout().orElseThrow().getPolicy();

        assertThat(found.getSelection().getPriorityValues()).containsExactlyInAnyOrder("KR", "KR ");
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 필수 카나리 컬럼이 일부만 비면 DB 가 거부한다")
    void rejectsPartialRolloutColumns() {
        Long campaignId = persist(new Campaign(
                new CampaignName("campaign"), persistArtifact(), conditionOf(), RolloutPolicyFixture.ratio(), START));

        assertThatThrownBy(
                        () -> em.createNativeQuery("UPDATE campaign SET rollout_stage_started_at = NULL WHERE id = :id")
                                .setParameter("id", campaignId)
                                .executeUpdate())
                .isInstanceOf(PersistenceException.class);
    }

    private Long persistArtifact() {
        Artifact artifact = new Artifact(
                new ArtifactRelease("model-a", "1.0.0"),
                new ArtifactFile("a".repeat(64), 1, "/firmware/model-a/1.0.0/firmware.bin"),
                SIGNATURE);
        em.persist(artifact);
        return artifact.getId();
    }

    private Long persist(Campaign campaign) {
        em.persist(campaign);
        em.flush();
        return campaign.getId();
    }

    private static CampaignCondition conditionOf() {
        return new CampaignCondition(new CampaignTarget("model-a", null, null, null), VersionRange.unbounded(), PERIOD);
    }
}
