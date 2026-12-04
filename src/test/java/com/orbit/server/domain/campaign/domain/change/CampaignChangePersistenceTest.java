package com.orbit.server.domain.campaign.domain.change;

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
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 사유를 쓰는 도메인 메서드와 따로 매핑과 DB 제약만 확인하도록 행은 native UPDATE 로 채운다
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class CampaignChangePersistenceTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final CampaignPeriod PERIOD = new CampaignPeriod(START, START.plus(Duration.ofDays(1)));

    @Autowired
    private EntityManager em;

    @Test
    @DisplayName("#191: 상태를 바꾼 적 없는 캠페인은 마지막 변경 사유가 없다")
    void restoresCampaignWithoutLastChange() {
        Long campaignId = persistCampaign();
        em.clear();

        assertThat(em.find(Campaign.class, campaignId).getLastChange()).isEmpty();
    }

    @Test
    @DisplayName("#191: 수동 변경 사유는 판정 수치 없이 복원한다")
    void restoresManualChange() {
        Long campaignId = persistCampaign();
        update(campaignId, "'PROMOTED'", "'MANUAL'", "NULL", "NULL");
        em.clear();

        assertThat(em.find(Campaign.class, campaignId).getLastChange())
                .contains(CampaignChange.manual(CampaignChangeAction.PROMOTED, START));
    }

    @Test
    @DisplayName("#191: 자동 변경 사유는 판정 수치와 함께 복원한다")
    void restoresAutoChangeWithVerdict() {
        Long campaignId = persistCampaign();
        update(campaignId, "'PAUSED'", "'AUTO'", "40", "10");
        em.clear();

        assertThat(em.find(Campaign.class, campaignId).getLastChange())
                .contains(new CampaignChange(
                        CampaignChangeAction.PAUSED, CampaignChangeTrigger.AUTO, START, new RolloutVerdict(40, 10)));
    }

    @Test
    @DisplayName("#191: 자동 변경인데 판정 수치가 없으면 DB 가 거부한다")
    void rejectsAutoChangeWithoutVerdict() {
        Long campaignId = persistCampaign();

        assertThatThrownBy(() -> update(campaignId, "'PAUSED'", "'AUTO'", "NULL", "NULL"))
                .isInstanceOf(PersistenceException.class);
    }

    @Test
    @DisplayName("#191: 수동 변경인데 판정 수치가 있으면 DB 가 거부한다")
    void rejectsManualChangeWithVerdict() {
        Long campaignId = persistCampaign();

        assertThatThrownBy(() -> update(campaignId, "'PAUSED'", "'MANUAL'", "1", "0"))
                .isInstanceOf(PersistenceException.class);
    }

    @Test
    @DisplayName("#191: 사유 컬럼이 일부만 비면 DB 가 거부한다")
    void rejectsPartialLastChange() {
        Long campaignId = persistCampaign();

        assertThatThrownBy(() -> update(campaignId, "'PAUSED'", "NULL", "NULL", "NULL"))
                .isInstanceOf(PersistenceException.class);
    }

    private void update(Long campaignId, String action, String trigger, String successCount, String failureCount) {
        em.createNativeQuery("UPDATE campaign SET last_change_action = " + action
                        + ", last_change_trigger = " + trigger
                        + ", last_changed_at = :changedAt"
                        + ", last_change_success_count = " + successCount
                        + ", last_change_failure_count = " + failureCount
                        + " WHERE id = :id")
                .setParameter("changedAt", START)
                .setParameter("id", campaignId)
                .executeUpdate();
    }

    private Long persistCampaign() {
        Artifact artifact = new Artifact(
                new ArtifactRelease("model-a", "1.0.0"),
                new ArtifactFile("a".repeat(64), 1, "/firmware/model-a/1.0.0/firmware.bin"),
                SIGNATURE);
        em.persist(artifact);
        Campaign campaign = new Campaign(
                new CampaignName("campaign"),
                artifact.getId(),
                new CampaignCondition(
                        new CampaignTarget("model-a", null, null, null), VersionRange.unbounded(), PERIOD));
        em.persist(campaign);
        em.flush();
        return campaign.getId();
    }
}
