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
import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicyFixture;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotion;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotionMode;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStages;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.campaign.dto.command.ChangeRolloutPolicyCommand;
import com.orbit.server.domain.campaign.dto.result.CampaignDetail;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.error.InvalidValueException;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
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
class RolloutPolicyChangeServiceTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final CampaignPeriod PERIOD = new CampaignPeriod(START, START.plus(Duration.ofDays(1)));

    @Autowired
    private RolloutPolicyChangeService service;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private EntityManager em;

    @ParameterizedTest
    @EnumSource(value = CampaignStatus.class, names = "INACTIVE", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("#191: 활성·일시 중지 캠페인의 정책을 바꿔 저장하고 상세를 돌려준다")
    void changesPolicy(CampaignStatus status) {
        Long campaignId = saveAndClear(RolloutPolicyFixture.ratio(), status);
        ChangeRolloutPolicyCommand command = new ChangeRolloutPolicyCommand(
                new RolloutStages(List.of(1, 50, 100)),
                new RolloutPromotion(RolloutPromotionMode.AUTO, new AutoPromotionCondition(95, 10, 60)),
                new AutoHaltCondition(5, 20));

        CampaignDetail detail = service.changePolicy(campaignId, command);

        assertThat(detail.rollout().stages()).containsExactly(1, 50, 100);
        assertThat(detail.rollout().promotion()).isEqualTo(RolloutPromotionMode.AUTO);
        RolloutPolicy found = reload(campaignId).getRollout().orElseThrow().getPolicy();
        assertThat(found.getStages().getCumulativePercents()).containsExactly(1, 50, 100);
        assertThat(found.getAutoHalt()).contains(new AutoHaltCondition(5, 20));
    }

    @Test
    @DisplayName("#191: 이미 시작한 단계의 비율을 바꾸면 InvalidValueException 이고 바꾸지 않는다")
    void rejectsChangingStartedStage() {
        Long campaignId = saveAndClear(RolloutPolicyFixture.ratio(), CampaignStatus.ACTIVE);

        assertThatThrownBy(() -> service.changePolicy(campaignId, manualWithStages(2, 10, 100)))
                .isInstanceOf(InvalidValueException.class);
        assertThat(reload(campaignId)
                        .getRollout()
                        .orElseThrow()
                        .getPolicy()
                        .getStages()
                        .getCumulativePercents())
                .containsExactly(1, 10, 100);
    }

    @Test
    @DisplayName("#191: 단계 수를 바꾸면 InvalidValueException")
    void rejectsChangingStageCount() {
        Long campaignId = saveAndClear(RolloutPolicyFixture.ratio(), CampaignStatus.ACTIVE);

        assertThatThrownBy(() -> service.changePolicy(campaignId, manualWithStages(1, 10, 50, 100)))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("#191: 비활성 캠페인이면 ROLLOUT_POLICY_NOT_CHANGEABLE")
    void rejectsInactiveCampaign() {
        Long campaignId = saveAndClear(RolloutPolicyFixture.ratio(), CampaignStatus.INACTIVE);

        assertRejected(campaignId, CampaignErrorCode.ROLLOUT_POLICY_NOT_CHANGEABLE);
    }

    @Test
    @DisplayName("#191: 카나리 정책이 없으면 ROLLOUT_NOT_CONFIGURED")
    void rejectsWithoutRollout() {
        Long campaignId = saveAndClear(null, CampaignStatus.ACTIVE);

        assertRejected(campaignId, CampaignErrorCode.ROLLOUT_NOT_CONFIGURED);
    }

    @Test
    @DisplayName("#191: 캠페인이 없으면 CAMPAIGN_NOT_FOUND")
    void rejectsNotFound() {
        assertRejected(Long.MAX_VALUE, CampaignErrorCode.CAMPAIGN_NOT_FOUND);
    }

    private void assertRejected(Long campaignId, CampaignErrorCode errorCode) {
        assertThatThrownBy(() -> service.changePolicy(campaignId, manualWithStages(1, 10, 100)))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", errorCode);
    }

    private static ChangeRolloutPolicyCommand manualWithStages(Integer... percents) {
        return new ChangeRolloutPolicyCommand(
                new RolloutStages(List.of(percents)), new RolloutPromotion(RolloutPromotionMode.MANUAL, null), null);
    }

    // policy 가 null 이면 카나리 정책 없는 캠페인
    private Long saveAndClear(RolloutPolicy policy, CampaignStatus status) {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.1.0");
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        em.persist(artifact);
        CampaignCondition condition = new CampaignCondition(
                new CampaignTarget("model-a", Set.of(), Set.of(), Set.of()), VersionRange.unbounded(), PERIOD);
        Campaign campaign = policy == null
                ? new Campaign(new CampaignName("campaign"), artifact.getId(), condition)
                : new Campaign(
                        new CampaignName("campaign"),
                        artifact.getId(),
                        condition,
                        policy,
                        new StageAudience(0, 0),
                        START);
        campaign.changeStatus(status, START);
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
