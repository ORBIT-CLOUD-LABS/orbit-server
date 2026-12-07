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
import com.orbit.server.domain.campaign.domain.change.CampaignChange;
import com.orbit.server.domain.campaign.domain.change.CampaignChangeAction;
import com.orbit.server.domain.campaign.domain.change.RolloutVerdict;
import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicyFixture;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.campaign.dto.command.ReportedVehicleCommand;
import com.orbit.server.domain.campaign.dto.result.RolloutJudgeOutcome;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.global.error.BusinessException;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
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
class RolloutAutoJudgeServiceTest {

    // 비율 [1, 10, 100]: 1단계는 버킷 10,000 미만, 2단계는 100,000 미만
    private static final int STAGE_1_CUTOFF = 10_000;
    private static final int STAGE_2_CUTOFF = 100_000;

    // 성공률 90%·보고 10건·대기 없음
    private static final AutoPromotionCondition AUTO_PROMOTION = new AutoPromotionCondition(90, 10, 0);
    // 실패율 20% 초과·보고 10건
    private static final AutoHaltCondition AUTO_HALT = new AutoHaltCondition(20, 10);

    @Autowired
    private RolloutAutoJudgeService service;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private EntityManager em;

    @Autowired
    private Clock clock;

    private int savedArtifacts;

    @Test
    @DisplayName("#193: 현재 단계 결과가 자동 승격 조건을 모두 충족하면 다음 단계로 올리고 자동 판정 사유를 남긴다")
    void promotesWhenConditionsAreMet() {
        Long campaignId = saveAndClear(RolloutPolicyFixture.judgedBy(AUTO_PROMOTION, null), currentPeriod());

        RolloutJudgeOutcome outcome = service.judge(campaignId, stage1Results(campaignId, 10, 0));

        assertThat(outcome).isEqualTo(RolloutJudgeOutcome.PROMOTED);
        Campaign found = reload(campaignId);
        CampaignRollout rollout = found.getRollout().orElseThrow();
        assertThat(rollout.getCurrentStage()).isEqualTo(2);
        assertThat(found.getLastChange())
                .contains(CampaignChange.auto(
                        CampaignChangeAction.PROMOTED, rollout.getStageStartedAt(), new RolloutVerdict(10, 0)));
    }

    @Test
    @DisplayName("#193: 자동 승격 조건을 충족하지 못하면 단계와 마지막 변경 사유를 그대로 둔다")
    void staysWhenConditionsAreUnmet() {
        Long campaignId = saveAndClear(RolloutPolicyFixture.judgedBy(AUTO_PROMOTION, null), currentPeriod());

        RolloutJudgeOutcome outcome = service.judge(campaignId, stage1Results(campaignId, 9, 0));

        assertThat(outcome).isEqualTo(RolloutJudgeOutcome.STAYED);
        Campaign found = reload(campaignId);
        assertThat(found.getRollout().orElseThrow().getCurrentStage()).isEqualTo(1);
        assertThat(found.getLastChange()).isEmpty();
    }

    @Test
    @DisplayName("#193: 현재 단계에 새로 포함된 차량의 결과만 센다")
    void countsOnlyVehiclesNewlyIncludedInCurrentStage() {
        Long campaignId = saveAndClear(RolloutPolicyFixture.judgedBy(AUTO_PROMOTION, null), currentPeriod());
        List<ReportedVehicleCommand> stage1Results = stage1Results(campaignId, 10, 0);
        service.judge(campaignId, stage1Results);

        // 2단계로 오른 뒤에는 1단계 차량의 성공 10건이 2단계 조건을 채우지 않는다
        RolloutJudgeOutcome outcome = service.judge(campaignId, stage1Results);

        assertThat(outcome).isEqualTo(RolloutJudgeOutcome.STAYED);
        assertThat(reload(campaignId).getRollout().orElseThrow().getCurrentStage())
                .isEqualTo(2);
    }

    @Test
    @DisplayName("#193: 아직 현재 단계에 들지 않은 차량의 결과는 세지 않는다")
    void ignoresVehiclesOutsideCurrentStage() {
        Long campaignId = saveAndClear(RolloutPolicyFixture.judgedBy(AUTO_PROMOTION, null), currentPeriod());
        List<ReportedVehicleCommand> stage2Results = reportedWithin(campaignId, STAGE_1_CUTOFF, STAGE_2_CUTOFF, 10, 0);

        assertThat(service.judge(campaignId, stage2Results)).isEqualTo(RolloutJudgeOutcome.STAYED);
    }

    @Test
    @DisplayName("#193: 실패율이 기준을 넘으면 일시 중지하고 자동 판정 사유를 남긴다. 승격 조건을 함께 충족해도 중단이 먼저다")
    void haltsBeforePromoting() {
        // 성공률 70% ≥ 50% 라 승격 조건도 충족한다
        RolloutPolicy policy = RolloutPolicyFixture.judgedBy(new AutoPromotionCondition(50, 10, 0), AUTO_HALT);
        Long campaignId = saveAndClear(policy, currentPeriod());
        Instant before = clock.instant();

        RolloutJudgeOutcome outcome = service.judge(campaignId, stage1Results(campaignId, 7, 3));

        assertThat(outcome).isEqualTo(RolloutJudgeOutcome.HALTED);
        Campaign found = reload(campaignId);
        assertThat(found.getStatus()).isEqualTo(CampaignStatus.PAUSED);
        assertThat(found.getRollout().orElseThrow().getCurrentStage()).isEqualTo(1);
        assertThat(found.getLastChange()).hasValueSatisfying(change -> {
            assertThat(change.changedAt()).isAfterOrEqualTo(before);
            assertThat(change)
                    .isEqualTo(CampaignChange.auto(
                            CampaignChangeAction.PAUSED, change.changedAt(), new RolloutVerdict(7, 3)));
        });
    }

    @Test
    @DisplayName("#193: 수동 승격 캠페인도 자동 중단 기준을 입력했으면 중단한다")
    void haltsManualRollout() {
        Long campaignId = saveAndClear(RolloutPolicyFixture.judgedBy(null, AUTO_HALT), currentPeriod());

        assertThat(service.judge(campaignId, stage1Results(campaignId, 7, 3))).isEqualTo(RolloutJudgeOutcome.HALTED);
    }

    @Test
    @DisplayName("#193: 일시 중지했거나 적용 기간 밖이거나 카나리 정책이 없는 캠페인은 바꾸지 않는다")
    void staysWhenNotRollingOut() {
        RolloutPolicy policy = RolloutPolicyFixture.judgedBy(AUTO_PROMOTION, AUTO_HALT);
        Long paused = saveAndClear(policy, currentPeriod());
        campaignRepository.findById(paused).orElseThrow().changeStatus(CampaignStatus.PAUSED, clock.instant());
        Long ended = saveAndClear(RolloutPolicyFixture.judgedBy(AUTO_PROMOTION, AUTO_HALT), endedPeriod());
        Long withoutRollout = saveAndClear(null, currentPeriod());

        assertThat(service.judge(paused, stage1Results(paused, 10, 0))).isEqualTo(RolloutJudgeOutcome.STAYED);
        assertThat(service.judge(ended, stage1Results(ended, 10, 0))).isEqualTo(RolloutJudgeOutcome.STAYED);
        assertThat(service.judge(withoutRollout, stage1Results(withoutRollout, 10, 0)))
                .isEqualTo(RolloutJudgeOutcome.STAYED);
        assertThat(reload(paused).getRollout().orElseThrow().getCurrentStage()).isEqualTo(1);
        assertThat(reload(ended).getLastChange()).isEmpty();
    }

    @Test
    @DisplayName("#193: 없는 캠페인은 CAMPAIGN_NOT_FOUND 로 거부한다")
    void rejectsUnknownCampaign() {
        assertThatThrownBy(() -> service.judge(Long.MAX_VALUE, List.of()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(CampaignErrorCode.CAMPAIGN_NOT_FOUND);
    }

    @Test
    @DisplayName("#193: 배포 중이고 자동 판정 기준이 있는 캠페인만 판정 후보다")
    void findsCandidates() {
        Long autoPromoting = saveAndClear(RolloutPolicyFixture.judgedBy(AUTO_PROMOTION, null), currentPeriod());
        Long manualWithHalt = saveAndClear(RolloutPolicyFixture.judgedBy(null, AUTO_HALT), currentPeriod());
        Long manualWithoutHalt = saveAndClear(RolloutPolicyFixture.ratio(), currentPeriod());
        Long ended = saveAndClear(RolloutPolicyFixture.judgedBy(AUTO_PROMOTION, AUTO_HALT), endedPeriod());
        Long withoutRollout = saveAndClear(null, currentPeriod());
        Long paused = saveAndClear(RolloutPolicyFixture.judgedBy(AUTO_PROMOTION, AUTO_HALT), currentPeriod());
        campaignRepository.findById(paused).orElseThrow().changeStatus(CampaignStatus.PAUSED, clock.instant());
        Long lastStage = saveAndClear(RolloutPolicyFixture.judgedBy(AUTO_PROMOTION, null), currentPeriod());
        Campaign atLastStage = campaignRepository.findById(lastStage).orElseThrow();
        atLastStage.promote(new StageAudience(0, 0), clock.instant());
        atLastStage.promote(new StageAudience(0, 0), clock.instant());
        em.flush();
        em.clear();

        assertThat(service.findCandidateIds())
                .contains(autoPromoting, manualWithHalt)
                .doesNotContain(manualWithoutHalt, ended, withoutRollout, paused, lastStage);
    }

    private static List<ReportedVehicleCommand> stage1Results(Long campaignId, int succeeded, int failed) {
        return reportedWithin(campaignId, 0, STAGE_1_CUTOFF, succeeded, failed);
    }

    // 버킷은 캠페인 ID 와 차량 식별자의 해시라, 원하는 단계에 드는 식별자를 찾아 쓴다
    private static List<ReportedVehicleCommand> reportedWithin(
            Long campaignId, int fromBucket, int toBucket, int succeeded, int failed) {
        List<String> externalIds = Stream.iterate(0, i -> i + 1)
                .map(i -> "vehicle-" + i)
                .filter(externalId -> {
                    int bucket = RolloutBucket.of(campaignId, externalId).value();
                    return bucket >= fromBucket && bucket < toBucket;
                })
                .limit((long) succeeded + failed)
                .toList();
        return Stream.concat(
                        externalIds.subList(0, succeeded).stream().map(id -> reported(id, true)),
                        externalIds.subList(succeeded, externalIds.size()).stream()
                                .map(id -> reported(id, false)))
                .toList();
    }

    private static ReportedVehicleCommand reported(String externalId, boolean succeeded) {
        return new ReportedVehicleCommand(externalId, "KR", "factory-1", succeeded);
    }

    private CampaignPeriod currentPeriod() {
        Instant now = clock.instant();
        return new CampaignPeriod(now.minus(Duration.ofHours(1)), now.plus(Duration.ofDays(1)));
    }

    private CampaignPeriod endedPeriod() {
        Instant now = clock.instant();
        return new CampaignPeriod(now.minus(Duration.ofDays(2)), now.minus(Duration.ofDays(1)));
    }

    private Long saveAndClear(RolloutPolicy policy, CampaignPeriod period) {
        // 한 테스트에서 캠페인을 여러 개 저장하므로 차종·버전이 겹치지 않게 버전을 하나씩 올린다
        ArtifactRelease release = new ArtifactRelease("model-a", "1.1." + savedArtifacts++);
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        em.persist(artifact);
        CampaignCondition condition = new CampaignCondition(
                new CampaignTarget("model-a", Set.of(), Set.of(), Set.of()), VersionRange.unbounded(), period);
        Campaign campaign = policy == null
                ? new Campaign(new CampaignName("campaign"), artifact.getId(), condition)
                : new Campaign(
                        new CampaignName("campaign"),
                        artifact.getId(),
                        condition,
                        policy,
                        new StageAudience(0, 0),
                        period.startAt());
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
