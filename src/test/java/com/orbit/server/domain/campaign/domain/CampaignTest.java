package com.orbit.server.domain.campaign.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.domain.campaign.domain.change.CampaignChange;
import com.orbit.server.domain.campaign.domain.change.CampaignChangeAction;
import com.orbit.server.domain.campaign.domain.change.RolloutVerdict;
import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.RolloutJudgement;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicyFixture;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotion;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotionMode;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelection;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelectionMethod;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStages;
import com.orbit.server.domain.campaign.domain.rollout.StageResults;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.shared.VehicleAttributes;
import com.orbit.server.global.error.InvalidValueException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class CampaignTest {

    private static final Long ARTIFACT_ID = 1L;
    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final CampaignPeriod PERIOD = new CampaignPeriod(START, START.plus(Duration.ofDays(1)));
    private static final CampaignTarget TARGET =
            new CampaignTarget("model-a", Set.of("hw-1", "hw-2"), Set.of("KR"), Set.of("factory-1", "factory-2"));
    private static final VersionRange RANGE = new VersionRange("1.0.0", "1.0.9");
    // 대상 수가 결과에 영향을 주지 않는 테스트에서 쓴다
    private static final StageAudience NO_VEHICLES = new StageAudience(0, 0);

    private final Campaign campaign = campaignOf(ARTIFACT_ID, conditionOf(TARGET, RANGE));

    @Test
    @DisplayName("CAMPAIGN-POL-001: 파일과 대상 조건이 모두 같으면 중복이다")
    void duplicatesWhenSameArtifactAndTarget() {
        CampaignTarget sameTarget =
                new CampaignTarget("model-a", Set.of("hw-2", "hw-1"), Set.of("KR"), Set.of("factory-2", "factory-1"));
        Campaign other = campaignOf(ARTIFACT_ID, conditionOf(sameTarget, new VersionRange("1.0.0", "1.0.9")));

        assertThat(campaign.duplicates(other)).isTrue();
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 현재 버전 범위의 표기가 달라도 비교 규칙상 같으면 중복이다")
    void duplicatesWhenVersionRangeIsEquivalent() {
        Campaign other = campaignOf(ARTIFACT_ID, conditionOf(TARGET, new VersionRange("1.0", "1.0.9.0")));

        assertThat(campaign.duplicates(other)).isTrue();
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 적용 기간이 달라도 파일과 대상 조건이 같으면 중복이다")
    void duplicatesRegardlessOfPeriod() {
        CampaignPeriod later = new CampaignPeriod(START.plus(Duration.ofDays(7)), START.plus(Duration.ofDays(8)));
        Campaign other = campaignOf(ARTIFACT_ID, new CampaignCondition(TARGET, RANGE, later));

        assertThat(campaign.duplicates(other)).isTrue();
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 파일이 다르면 중복이 아니다")
    void notDuplicateWhenDifferentArtifact() {
        Campaign other = campaignOf(2L, conditionOf(TARGET, RANGE));

        assertThat(campaign.duplicates(other)).isFalse();
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: HW 버전이 일부만 겹치면 중복이 아니다")
    void notDuplicateWhenHwVersionsPartiallyOverlap() {
        CampaignTarget target =
                new CampaignTarget("model-a", Set.of("hw-1"), Set.of("KR"), Set.of("factory-1", "factory-2"));
        Campaign other = campaignOf(ARTIFACT_ID, conditionOf(target, RANGE));

        assertThat(campaign.duplicates(other)).isFalse();
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 지역이 다르면 중복이 아니다")
    void notDuplicateWhenDifferentRegions() {
        CampaignTarget target =
                new CampaignTarget("model-a", Set.of("hw-1", "hw-2"), Set.of(), Set.of("factory-1", "factory-2"));
        Campaign other = campaignOf(ARTIFACT_ID, conditionOf(target, RANGE));

        assertThat(campaign.duplicates(other)).isFalse();
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 생산 공장이 다르면 중복이 아니다")
    void notDuplicateWhenDifferentFactories() {
        CampaignTarget target = new CampaignTarget("model-a", Set.of("hw-1", "hw-2"), Set.of("KR"), Set.of());
        Campaign other = campaignOf(ARTIFACT_ID, conditionOf(target, RANGE));

        assertThat(campaign.duplicates(other)).isFalse();
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 현재 버전 범위가 다르면 중복이 아니다")
    void notDuplicateWhenDifferentVersionRange() {
        Campaign other = campaignOf(ARTIFACT_ID, conditionOf(TARGET, VersionRange.unbounded()));

        assertThat(campaign.duplicates(other)).isFalse();
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001(#189): 카나리 정책만 다르면 중복이다")
    void duplicatesRegardlessOfRollout() {
        Campaign other = new Campaign(
                new CampaignName("campaign"),
                ARTIFACT_ID,
                conditionOf(TARGET, RANGE),
                RolloutPolicyFixture.ratio(),
                NO_VEHICLES,
                START);

        assertThat(campaign.duplicates(other)).isTrue();
    }

    @Test
    @DisplayName("#190: 카나리 정책 없는 캠페인은 모든 차량이 현재 단계에 포함된다")
    void includesEveryVehicleWithoutRollout() {
        assertThat(campaign.includesAtCurrentStage("vehicle-001", vehicleOf("hw-1", "1.0.5")))
                .isTrue();
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 카나리 정책 없이 등록한 캠페인은 정책이 없다")
    void hasNoRolloutWithoutPolicy() {
        assertThat(campaign.getRollout()).isEmpty();
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 적용 기간 시작 전에 등록하면 첫 단계는 기간 시작 시각에 시작한다")
    void startsFirstStageAtPeriodStartWhenRegisteredBefore() {
        Campaign registered = new Campaign(
                new CampaignName("campaign"),
                ARTIFACT_ID,
                conditionOf(TARGET, RANGE),
                RolloutPolicyFixture.ratio(),
                NO_VEHICLES,
                START.minus(Duration.ofHours(1)));

        CampaignRollout rollout = registered.getRollout().orElseThrow();
        assertThat(rollout.getCurrentStage()).isEqualTo(1);
        assertThat(rollout.getStageStartedAt()).isEqualTo(START);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 적용 기간 중에 등록하면 첫 단계는 등록 시각에 시작한다")
    void startsFirstStageAtRegistrationWhenRegisteredDuringPeriod() {
        Instant registeredAt = START.plus(Duration.ofHours(1));
        Campaign registered = new Campaign(
                new CampaignName("campaign"),
                ARTIFACT_ID,
                conditionOf(TARGET, RANGE),
                RolloutPolicyFixture.ratio(),
                NO_VEHICLES,
                registeredAt);

        assertThat(registered.getRollout().orElseThrow().getStageStartedAt()).isEqualTo(registeredAt);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 우선 지역이 대상 지역 밖이면 거부한다")
    void rejectsPriorityOutsideTarget() {
        RolloutPolicy policy = RolloutPolicyFixture.prioritizing(RolloutSelectionMethod.REGION_PRIORITY, "US");

        assertThatThrownBy(() -> new Campaign(
                        new CampaignName("campaign"),
                        ARTIFACT_ID,
                        conditionOf(TARGET, RANGE),
                        policy,
                        NO_VEHICLES,
                        START))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 차종·HW·지역·현재 버전 범위·적용 기간을 모두 만족하면 대상이다")
    void targetsVehicleMatchingAllConditions() {
        assertThat(campaign.targets(vehicleOf("hw-1", "1.0.5"), START)).isTrue();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 대상 HW 버전이 아니면 대상이 아니다")
    void notTargetWhenOutOfTarget() {
        assertThat(campaign.targets(vehicleOf("hw-3", "1.0.5"), START)).isFalse();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 현재 버전이 범위 밖이면 대상이 아니다")
    void notTargetWhenVersionOutOfRange() {
        assertThat(campaign.targets(vehicleOf("hw-1", "1.0.10"), START)).isFalse();
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 적용 기간 밖이면 대상이 아니다")
    void notTargetWhenOutOfPeriod() {
        assertThat(campaign.targets(vehicleOf("hw-1", "1.0.5"), START.minusMillis(1)))
                .isFalse();
    }

    @Test
    @DisplayName("캠페인 진행 현황: 적용 기간 밖이어도 대상 조건을 만족하면 조건 대상이다")
    void includesVehicleRegardlessOfPeriod() {
        assertThat(campaign.includes(vehicleOf("hw-1", "1.0.5"))).isTrue();
    }

    @Test
    @DisplayName("캠페인 진행 현황: 비활성이어도 대상 조건을 만족하면 조건 대상이다")
    void includesVehicleRegardlessOfStatus() {
        campaign.changeStatus(CampaignStatus.INACTIVE, START);

        assertThat(campaign.includes(vehicleOf("hw-1", "1.0.5"))).isTrue();
    }

    @Test
    @DisplayName("캠페인 진행 현황: 현재 버전이 범위 밖이면 조건 대상이 아니다")
    void notIncludesVehicleOutOfVersionRange() {
        assertThat(campaign.includes(vehicleOf("hw-1", "1.0.10"))).isFalse();
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 활성이고 적용 기간 안이면 배포 중이다")
    void activeWhenActiveStatusAndInPeriod() {
        assertThat(campaign.isActiveAt(START)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = CampaignStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("MANIFEST-POL-001: 일시 중지·비활성이면 적용 기간 안이어도 배포 중이 아니다")
    void notActiveWhenNotActiveStatus(CampaignStatus status) {
        campaign.changeStatus(status, START);

        assertThat(campaign.isActiveAt(START)).isFalse();
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 일시 중지했고 적용 기간 안이면 일시 중지 중이다")
    void pausedWhenPausedStatusAndInPeriod() {
        campaign.changeStatus(CampaignStatus.PAUSED, START);

        assertThat(campaign.isPausedAt(START)).isTrue();
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 일시 중지했어도 적용 기간이 끝났으면 일시 중지 중이 아니다")
    void notPausedAfterEnd() {
        campaign.changeStatus(CampaignStatus.PAUSED, START);

        assertThat(campaign.isPausedAt(PERIOD.endAt())).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = CampaignStatus.class, names = "PAUSED", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("MANIFEST-POL-001: 활성·비활성이면 일시 중지 중이 아니다")
    void notPausedWhenNotPausedStatus(CampaignStatus status) {
        campaign.changeStatus(status, START);

        assertThat(campaign.isPausedAt(START)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
        "ACTIVE, ACTIVE",
        "ACTIVE, PAUSED",
        "ACTIVE, INACTIVE",
        "PAUSED, ACTIVE",
        "PAUSED, PAUSED",
        "PAUSED, INACTIVE",
        "INACTIVE, INACTIVE"
    })
    @DisplayName("캠페인 상태 변경: 활성·일시 중지는 서로 오가고 비활성으로 끝낼 수 있으며, 같은 상태로 바꾸면 그대로 둔다")
    void changesStatus(CampaignStatus from, CampaignStatus to) {
        campaign.changeStatus(from, START);

        campaign.changeStatus(to, START);

        assertThat(campaign.getStatus()).isEqualTo(to);
    }

    @ParameterizedTest
    @EnumSource(value = CampaignStatus.class, names = "INACTIVE", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("캠페인 상태 변경: 비활성 캠페인은 다시 활성·일시 중지로 바꿀 수 없다")
    void rejectsChangeFromInactive(CampaignStatus to) {
        campaign.changeStatus(CampaignStatus.INACTIVE, START);

        assertThat(campaign.canChangeStatusTo(to)).isFalse();
        assertThatThrownBy(() -> campaign.changeStatus(to, START)).isInstanceOf(IllegalStateException.class);
        assertThat(campaign.getStatus()).isEqualTo(CampaignStatus.INACTIVE);
    }

    @ParameterizedTest
    @CsvSource({"ACTIVE, PAUSED, PAUSED", "PAUSED, ACTIVE, RESUMED", "PAUSED, INACTIVE, DEACTIVATED"})
    @DisplayName("#191: 관리자가 상태를 바꾸면 마지막 변경 사유를 수동 변경으로 남긴다")
    void recordsManualStatusChange(CampaignStatus from, CampaignStatus to, CampaignChangeAction action) {
        campaign.changeStatus(from, START);
        Instant changedAt = START.plus(Duration.ofMinutes(1));

        campaign.changeStatus(to, changedAt);

        assertThat(campaign.getLastChange()).contains(CampaignChange.manual(action, changedAt));
    }

    @Test
    @DisplayName("#191: 등록한 뒤 상태를 바꾼 적 없으면 마지막 변경 사유가 없다")
    void hasNoLastChangeWhenNeverChanged() {
        assertThat(campaign.getLastChange()).isEmpty();
    }

    @Test
    @DisplayName("#191: 같은 상태로 바꾸면 마지막 변경 사유를 덮어쓰지 않는다")
    void keepsLastChangeWhenSameStatus() {
        campaign.changeStatus(CampaignStatus.PAUSED, START);

        campaign.changeStatus(CampaignStatus.PAUSED, START.plus(Duration.ofMinutes(1)));

        assertThat(campaign.getLastChange()).contains(CampaignChange.manual(CampaignChangeAction.PAUSED, START));
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 적용 기간 시작 전이면 배포 중이 아니다")
    void notActiveBeforeStart() {
        assertThat(campaign.isActiveAt(START.minusMillis(1))).isFalse();
    }

    @Test
    @DisplayName("MANIFEST-POL-001: 적용 기간 종료 시각부터는 배포 중이 아니다")
    void notActiveFromEnd() {
        assertThat(campaign.isActiveAt(PERIOD.endAt())).isFalse();
    }

    @Test
    @DisplayName("#191: 수동 승격하면 다음 단계를 시작하고 마지막 변경 사유를 수동 승격으로 남긴다")
    void promotesToNextStage() {
        Campaign rolling = rolloutCampaign();
        Instant promotedAt = START.plus(Duration.ofHours(1));

        rolling.promote(NO_VEHICLES, promotedAt);

        CampaignRollout rollout = rolling.getRollout().orElseThrow();
        assertThat(rollout.getCurrentStage()).isEqualTo(2);
        assertThat(rollout.getStageStartedAt()).isEqualTo(promotedAt);
        assertThat(rolling.getLastChange()).contains(CampaignChange.manual(CampaignChangeAction.PROMOTED, promotedAt));
    }

    @Test
    @DisplayName("#191: 카나리 정책이 없는 캠페인은 승격할 수 없다")
    void rejectsPromotionWithoutRollout() {
        assertThatThrownBy(() -> campaign.promote(NO_VEHICLES, START)).isInstanceOf(IllegalStateException.class);
        assertThat(campaign.getLastChange()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = CampaignStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("#191: 일시 중지·비활성 캠페인은 승격할 수 없다")
    void rejectsPromotionWhenNotActive(CampaignStatus status) {
        Campaign rolling = rolloutCampaign();
        rolling.changeStatus(status, START);

        assertThatThrownBy(() -> rolling.promote(NO_VEHICLES, START)).isInstanceOf(IllegalStateException.class);
        assertThat(rolling.getRollout().orElseThrow().getCurrentStage()).isEqualTo(1);
    }

    @Test
    @DisplayName("#191: 적용 기간 밖이면 승격할 수 없다")
    void rejectsPromotionOutOfPeriod() {
        Campaign rolling = rolloutCampaign();

        assertThatThrownBy(() -> rolling.promote(NO_VEHICLES, START.minusMillis(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> rolling.promote(NO_VEHICLES, PERIOD.endAt()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(rolling.getLastChange()).isEmpty();
    }

    @Test
    @DisplayName("#191: 마지막 단계면 승격할 수 없고 마지막 변경 사유도 그대로다")
    void rejectsPromotionAtLastStage() {
        Campaign rolling = rolloutCampaign();
        rolling.promote(NO_VEHICLES, START);
        rolling.promote(NO_VEHICLES, START);
        Instant lastPromotedAt = START;

        assertThatThrownBy(() -> rolling.promote(NO_VEHICLES, START.plus(Duration.ofMinutes(1))))
                .isInstanceOf(IllegalStateException.class);
        assertThat(rolling.getLastChange())
                .contains(CampaignChange.manual(CampaignChangeAction.PROMOTED, lastPromotedAt));
    }

    @ParameterizedTest
    @EnumSource(value = CampaignStatus.class, names = "INACTIVE", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("#191: 활성·일시 중지 캠페인은 남은 단계 비율과 승격·중단 기준을 바꿀 수 있고, 사유는 남기지 않는다")
    void changesRolloutPolicy(CampaignStatus status) {
        Campaign rolling = rolloutCampaign();
        rolling.changeStatus(status, START);
        CampaignChange lastChange = rolling.getLastChange().orElse(null);
        AutoPromotionCondition autoCondition = new AutoPromotionCondition(95, 10, 60);
        AutoHaltCondition autoHalt = new AutoHaltCondition(5, 20);

        rolling.changeRolloutPolicy(
                new RolloutStages(List.of(1, 50, 100)),
                new RolloutPromotion(RolloutPromotionMode.AUTO, autoCondition),
                autoHalt);

        RolloutPolicy policy = rolling.getRollout().orElseThrow().getPolicy();
        assertThat(policy.getStages().getCumulativePercents()).containsExactly(1, 50, 100);
        assertThat(policy.getPromotion().getMode()).isEqualTo(RolloutPromotionMode.AUTO);
        assertThat(policy.getPromotion().getAutoCondition()).contains(autoCondition);
        assertThat(policy.getAutoHalt()).contains(autoHalt);
        assertThat(policy.getSelection().getMethod()).isEqualTo(RolloutSelectionMethod.RATIO);
        assertThat(rolling.getLastChange()).isEqualTo(Optional.ofNullable(lastChange));
    }

    @Test
    @DisplayName("#191: 정책을 바꿔도 현재 단계의 경계는 그대로라 이미 포함된 차량은 그대로 포함된다")
    void keepsIncludedVehiclesWhenPolicyChanged() {
        Campaign rolling = rolloutCampaign();
        rolling.promote(NO_VEHICLES, START);

        rolling.changeRolloutPolicy(
                new RolloutStages(List.of(1, 10, 100)),
                new RolloutPromotion(RolloutPromotionMode.AUTO, new AutoPromotionCondition(95, 10, 60)),
                null);

        // 2단계 10% = 버킷 100,000 미만
        CampaignRollout rollout = rolling.getRollout().orElseThrow();
        assertThat(rollout.getCurrentStage()).isEqualTo(2);
        assertThat(rollout.includes(new RolloutBucket(99_999), "KR", "factory-1"))
                .isTrue();
        assertThat(rollout.includes(new RolloutBucket(100_000), "KR", "factory-1"))
                .isFalse();
    }

    @Test
    @DisplayName("#191: 바꾼 단계 비율은 다음 승격의 경계에 쓴다")
    void usesChangedStagesOnNextPromotion() {
        Campaign rolling = new Campaign(
                new CampaignName("campaign"),
                ARTIFACT_ID,
                conditionOf(TARGET, RANGE),
                new RolloutPolicy(
                        new RolloutSelection(RolloutSelectionMethod.RATIO, null),
                        new RolloutStages(List.of(1, 10, 50, 100)),
                        new RolloutPromotion(RolloutPromotionMode.MANUAL, null),
                        null),
                NO_VEHICLES,
                START);

        rolling.changeRolloutPolicy(
                new RolloutStages(List.of(1, 20, 50, 100)),
                new RolloutPromotion(RolloutPromotionMode.MANUAL, null),
                null);
        rolling.promote(NO_VEHICLES, START);

        // 2단계 20% = 버킷 200,000 미만
        CampaignRollout rollout = rolling.getRollout().orElseThrow();
        assertThat(rollout.includes(new RolloutBucket(199_999), "KR", "factory-1"))
                .isTrue();
        assertThat(rollout.includes(new RolloutBucket(200_000), "KR", "factory-1"))
                .isFalse();
    }

    @Test
    @DisplayName("#191: 이미 시작한 단계의 비율을 바꾸면 거부하고 정책을 그대로 둔다")
    void rejectsChangingStartedStage() {
        Campaign rolling = rolloutCampaign();

        assertThatThrownBy(() -> rolling.changeRolloutPolicy(
                        new RolloutStages(List.of(2, 10, 100)),
                        new RolloutPromotion(RolloutPromotionMode.MANUAL, null),
                        null))
                .isInstanceOf(InvalidValueException.class);
        assertThat(rolling.getRollout().orElseThrow().getPolicy().getStages().getCumulativePercents())
                .containsExactly(1, 10, 100);
    }

    @Test
    @DisplayName("#191: 카나리 정책이 없거나 비활성 캠페인은 정책을 바꿀 수 없다")
    void rejectsPolicyChangeWithoutRolloutOrWhenInactive() {
        Campaign rolling = rolloutCampaign();
        rolling.changeStatus(CampaignStatus.INACTIVE, START);
        RolloutStages stages = new RolloutStages(List.of(1, 10, 100));
        RolloutPromotion promotion = new RolloutPromotion(RolloutPromotionMode.MANUAL, null);

        assertThatThrownBy(() -> campaign.changeRolloutPolicy(stages, promotion, null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> rolling.changeRolloutPolicy(stages, promotion, null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("#193: 배포 중인 카나리 캠페인은 정책의 판정 규칙을 따른다")
    void judgesRolloutWhenActive() {
        Campaign judged = judgedCampaign();

        assertThat(judged.judgeRollout(new StageResults(10, 0), START)).isEqualTo(RolloutJudgement.PROMOTE);
        assertThat(judged.judgeRollout(new StageResults(5, 5), START)).isEqualTo(RolloutJudgement.HALT);
    }

    @Test
    @DisplayName("#193: 일시 중지했거나 적용 기간 밖이거나 카나리 정책이 없으면 판정하지 않고 머문다")
    void staysWhenNotRollingOut() {
        Campaign paused = judgedCampaign();
        paused.changeStatus(CampaignStatus.PAUSED, START);
        StageResults failing = new StageResults(5, 5);

        assertThat(paused.judgeRollout(failing, START)).isEqualTo(RolloutJudgement.STAY);
        assertThat(judgedCampaign().judgeRollout(failing, PERIOD.endAt())).isEqualTo(RolloutJudgement.STAY);
        assertThat(campaign.judgeRollout(failing, START)).isEqualTo(RolloutJudgement.STAY);
    }

    @Test
    @DisplayName("#193: 자동 중단하면 일시 중지하고 마지막 변경 사유에 자동 판정과 근거 수치를 남긴다")
    void haltsAutomatically() {
        Campaign judged = judgedCampaign();
        Instant haltedAt = START.plus(Duration.ofMinutes(5));

        judged.haltAutomatically(new StageResults(5, 5), haltedAt);

        assertThat(judged.getStatus()).isEqualTo(CampaignStatus.PAUSED);
        assertThat(judged.getRollout().orElseThrow().getCurrentStage()).isEqualTo(1);
        assertThat(judged.getLastChange())
                .contains(CampaignChange.auto(CampaignChangeAction.PAUSED, haltedAt, new RolloutVerdict(5, 5)));
    }

    @Test
    @DisplayName("#193: 활성 상태가 아니면 자동 중단할 수 없다")
    void rejectsAutomaticHaltWhenNotActive() {
        Campaign judged = judgedCampaign();
        judged.changeStatus(CampaignStatus.INACTIVE, START);

        assertThatThrownBy(() -> judged.haltAutomatically(new StageResults(5, 5), START))
                .isInstanceOf(IllegalStateException.class);
        assertThat(judged.getStatus()).isEqualTo(CampaignStatus.INACTIVE);
    }

    @Test
    @DisplayName("#193: 자동 승격하면 다음 단계를 시작하고 마지막 변경 사유에 자동 판정과 근거 수치를 남긴다")
    void promotesAutomatically() {
        Campaign judged = judgedCampaign();
        Instant promotedAt = START.plus(Duration.ofHours(1));

        judged.promoteAutomatically(NO_VEHICLES, new StageResults(10, 0), promotedAt);

        CampaignRollout rollout = judged.getRollout().orElseThrow();
        assertThat(rollout.getCurrentStage()).isEqualTo(2);
        assertThat(rollout.getStageStartedAt()).isEqualTo(promotedAt);
        assertThat(judged.getLastChange())
                .contains(CampaignChange.auto(CampaignChangeAction.PROMOTED, promotedAt, new RolloutVerdict(10, 0)));
    }

    @Test
    @DisplayName("#193: 일시 중지한 캠페인은 자동 승격할 수 없다")
    void rejectsAutomaticPromotionWhenPaused() {
        Campaign judged = judgedCampaign();
        judged.changeStatus(CampaignStatus.PAUSED, START);

        assertThatThrownBy(() -> judged.promoteAutomatically(NO_VEHICLES, new StageResults(10, 0), START))
                .isInstanceOf(IllegalStateException.class);
        assertThat(judged.getRollout().orElseThrow().getCurrentStage()).isEqualTo(1);
    }

    // 단계 [1, 10, 100]·자동 승격(성공률 90%·보고 10건·대기 없음)·자동 중단(실패율 20% 초과·보고 10건)
    private static Campaign judgedCampaign() {
        return new Campaign(
                new CampaignName("campaign"),
                ARTIFACT_ID,
                conditionOf(TARGET, RANGE),
                RolloutPolicyFixture.judgedBy(new AutoPromotionCondition(90, 10, 0), new AutoHaltCondition(20, 10)),
                NO_VEHICLES,
                START);
    }

    // 단계 [1, 10, 100]·수동 승격
    private static Campaign rolloutCampaign() {
        return new Campaign(
                new CampaignName("campaign"),
                ARTIFACT_ID,
                conditionOf(TARGET, RANGE),
                RolloutPolicyFixture.ratio(),
                NO_VEHICLES,
                START);
    }

    private static TargetVehicle vehicleOf(String hwVersion, String currentVersion) {
        return new TargetVehicle(new VehicleAttributes("model-a", hwVersion, "KR", "factory-1"), currentVersion);
    }

    private static CampaignCondition conditionOf(CampaignTarget target, VersionRange range) {
        return new CampaignCondition(target, range, PERIOD);
    }

    private static Campaign campaignOf(Long artifactId, CampaignCondition condition) {
        return new Campaign(new CampaignName("campaign"), artifactId, condition);
    }
}
