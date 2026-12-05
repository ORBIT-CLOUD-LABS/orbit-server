package com.orbit.server.domain.campaign.domain.rollout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CampaignRolloutTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant PROMOTED_AT = START.plus(Duration.ofHours(1));
    // 대상 1000대 중 KR 100대
    private static final StageAudience KR_100_OF_1000 = new StageAudience(1000, 100);

    @Test
    @DisplayName("#190: 다음 단계를 시작하면 단계와 시작 시각이 바뀐다")
    void startsNextStage() {
        CampaignRollout rollout = new CampaignRollout(RolloutPolicyFixture.ratio(), KR_100_OF_1000, START);

        rollout.startNextStage(KR_100_OF_1000, PROMOTED_AT);

        assertThat(rollout.getCurrentStage()).isEqualTo(2);
        assertThat(rollout.getStageStartedAt()).isEqualTo(PROMOTED_AT);
    }

    @Test
    @DisplayName("#190: 다음 단계의 경계로 판정한다")
    void judgesWithNextStageCutoffs() {
        // 비율 [1, 10, 100]: 2단계 10% = 버킷 100,000 미만
        CampaignRollout rollout = new CampaignRollout(RolloutPolicyFixture.ratio(), KR_100_OF_1000, START);
        RolloutBucket bucket = new RolloutBucket(50_000);
        boolean beforePromotion = rollout.includes(bucket, "KR", "factory-1");

        rollout.startNextStage(KR_100_OF_1000, PROMOTED_AT);

        assertThat(beforePromotion).isFalse();
        assertThat(rollout.includes(bucket, "KR", "factory-1")).isTrue();
    }

    @Test
    @DisplayName("#190: 단계 사이에 우선 그룹이 늘어도 이미 포함된 차량은 다음 단계에서도 포함된다")
    void keepsIncludedVehiclesWhenPriorityGroupGrows() {
        // 1단계 1% = 10대 = KR 100대의 10% → KR 경계 100,000
        CampaignRollout rollout = new CampaignRollout(regionPriority(List.of(1, 2, 100)), KR_100_OF_1000, START);
        RolloutBucket included = new RolloutBucket(50_000);

        // 2단계 시작 때 KR 이 1000대로 늘면 2% = 20대 = KR 의 2% 라 다시 계산한 경계(20,000)가 이전보다 낮다
        rollout.startNextStage(new StageAudience(1000, 1000), PROMOTED_AT);

        assertThat(rollout.includes(included, "KR", "factory-1")).isTrue();
    }

    @Test
    @DisplayName("#190: 마지막 단계에서는 다음 단계를 시작할 수 없다")
    void rejectsStartingAfterLastStage() {
        CampaignRollout rollout = new CampaignRollout(RolloutPolicyFixture.ratio(), KR_100_OF_1000, START);
        rollout.startNextStage(KR_100_OF_1000, PROMOTED_AT);
        rollout.startNextStage(KR_100_OF_1000, PROMOTED_AT);

        assertThat(rollout.hasNextStage()).isFalse();
        assertThatThrownBy(() -> rollout.startNextStage(KR_100_OF_1000, PROMOTED_AT))
                .isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @CsvSource({"0, 1", "9999, 1", "10000, 2", "99999, 2", "100000, 3", "999999, 3"})
    @DisplayName("#192: 비율 방식은 차량을 처음 포함한 가장 낮은 단계로 가른다")
    void findsFirstIncludingStageByRatio(int bucket, int stage) {
        // 비율 [1, 10, 100]: 1단계 버킷 10,000 미만, 2단계 100,000 미만, 3단계 전체
        CampaignRollout rollout = new CampaignRollout(RolloutPolicyFixture.ratio(), KR_100_OF_1000, START);
        rollout.startNextStage(KR_100_OF_1000, PROMOTED_AT);
        rollout.startNextStage(KR_100_OF_1000, PROMOTED_AT);

        assertThat(stageOf(rollout, new RolloutBucket(bucket), "KR", "factory-1", KR_100_OF_1000))
                .hasValue(stage);
    }

    @Test
    @DisplayName("#192: 현재 단계에 포함되지 않은 차량은 단계가 없다")
    void hasNoStageOutsideCurrentStage() {
        CampaignRollout rollout = new CampaignRollout(RolloutPolicyFixture.ratio(), KR_100_OF_1000, START);

        assertThat(stageOf(rollout, new RolloutBucket(10_000), "KR", "factory-1", KR_100_OF_1000))
                .isEmpty();
    }

    @Test
    @DisplayName("#192: 우선 방식은 우선 그룹 차량을 먼저 채운 단계로 가른다")
    void findsFirstIncludingStageByPriority() {
        // [5, 30, 100], 1000대 중 KR 100대: 1단계는 KR 의 절반, 2단계는 KR 전체와 나머지 900대 중 200대
        CampaignRollout rollout = new CampaignRollout(regionPriority(List.of(5, 30, 100)), KR_100_OF_1000, START);
        rollout.startNextStage(KR_100_OF_1000, PROMOTED_AT);

        assertThat(stageOf(rollout, new RolloutBucket(400_000), "KR", "factory-1", KR_100_OF_1000))
                .hasValue(1);
        assertThat(stageOf(rollout, new RolloutBucket(600_000), "KR", "factory-1", KR_100_OF_1000))
                .hasValue(2);
        assertThat(stageOf(rollout, new RolloutBucket(200_000), "US", "factory-1", KR_100_OF_1000))
                .hasValue(2);
        assertThat(stageOf(rollout, new RolloutBucket(300_000), "US", "factory-1", KR_100_OF_1000))
                .isEmpty();
    }

    @Test
    @DisplayName("#192: 현재 단계는 저장한 경계로 판정해, 지금 대상 수로는 포함될 차량도 단계에 세지 않는다")
    void judgesCurrentStageWithStoredCutoffs() {
        // 2단계 시작 때 KR 이 1000대 전부라 2% 단계의 나머지 경계는 0 이다
        CampaignRollout rollout =
                new CampaignRollout(regionPriority(List.of(1, 2, 100)), new StageAudience(1000, 1000), START);
        rollout.startNextStage(new StageAudience(1000, 1000), PROMOTED_AT);

        // 지금 대상 수(KR 10대)로 다시 계산하면 2단계 나머지 경계가 0 보다 크다
        assertThat(stageOf(rollout, new RolloutBucket(0), "US", "factory-1", new StageAudience(1000, 10)))
                .isEmpty();
    }

    @Test
    @DisplayName("#192: 승격 뒤 우선 그룹이 늘어도 직전 단계 차량을 현재 단계로 세지 않는다")
    void keepsPreviousStageVehicleWhenPriorityGroupGrows() {
        // [5, 30, 100], 1000대 중 KR 100대: 1단계 KR 경계 500,000
        CampaignRollout rollout = new CampaignRollout(regionPriority(List.of(5, 30, 100)), KR_100_OF_1000, START);
        rollout.startNextStage(new StageAudience(1400, 500), PROMOTED_AT);

        // 지금 대상 수(KR 500대)로 다시 계산하면 1단계 KR 경계는 140,000 이라 이 차량을 2단계로 센다
        assertThat(stageOf(rollout, new RolloutBucket(300_000), "KR", "factory-1", new StageAudience(1400, 500)))
                .hasValue(1);
    }

    @Test
    @DisplayName("#192: 승격 뒤 우선 그룹 차량이 없어져도 직전 단계에서 받지 않은 차량을 직전 단계로 세지 않는다")
    void keepsPreviousStageCutoffWhenPriorityGroupDisappears() {
        // [5, 30, 100], 1000대 중 KR 100대: 1단계는 KR 만 받아 나머지 경계가 0 이다
        CampaignRollout rollout = new CampaignRollout(regionPriority(List.of(5, 30, 100)), KR_100_OF_1000, START);
        rollout.startNextStage(KR_100_OF_1000, PROMOTED_AT);

        // 지금 KR 이 0대라 다시 계산하면 1단계가 비율 방식 5%(버킷 50,000 미만)가 된다
        assertThat(stageOf(rollout, new RolloutBucket(10_000), "US", "factory-1", new StageAudience(1000, 0)))
                .hasValue(2);
    }

    @Test
    @DisplayName("#192: 수동 승격이면 자동 승격 충족 정도가 없다")
    void hasNoAutoPromotionProgressWhenManual() {
        CampaignRollout rollout = new CampaignRollout(RolloutPolicyFixture.ratio(), KR_100_OF_1000, START);

        assertThat(rollout.autoPromotionProgress(new StageResults(1, 0), PROMOTED_AT))
                .isEmpty();
    }

    @Test
    @DisplayName("#192: 자동 승격 충족 정도의 지난 시간은 현재 단계 시작 시각부터 잰다")
    void measuresElapsedFromStageStart() {
        CampaignRollout rollout = new CampaignRollout(autoPromotion(), KR_100_OF_1000, START);
        rollout.startNextStage(KR_100_OF_1000, PROMOTED_AT);

        AutoPromotionProgress progress = rollout.autoPromotionProgress(
                        new StageResults(1, 0), PROMOTED_AT.plus(Duration.ofMinutes(30)))
                .orElseThrow();

        assertThat(progress.elapsed()).isEqualTo(Duration.ofMinutes(30));
        assertThat(progress.results()).isEqualTo(new StageResults(1, 0));
    }

    @Test
    @DisplayName("#192: 단계 시작 시각 전이면 지난 시간은 0 이다")
    void countsNoElapsedBeforeStageStart() {
        CampaignRollout rollout = new CampaignRollout(autoPromotion(), KR_100_OF_1000, START);

        assertThat(rollout.autoPromotionProgress(new StageResults(0, 0), START.minusSeconds(1)))
                .hasValueSatisfying(progress -> assertThat(progress.elapsed()).isZero());
    }

    @Test
    @DisplayName("#192: 결과는 처음 포함된 단계에, 진행 전 차량은 단계에 들면 진행 중으로 아니면 대기로 센다")
    void tallyCountsVehiclesByFirstIncludingStage() {
        // 비율 [1, 10, 100] 의 2단계: 1단계 버킷 10,000 미만, 2단계 100,000 미만
        CampaignRollout rollout = new CampaignRollout(RolloutPolicyFixture.ratio(), KR_100_OF_1000, START);
        rollout.startNextStage(KR_100_OF_1000, PROMOTED_AT);
        RolloutStageTally tally = rollout.tally(KR_100_OF_1000);

        tally.addResult(new RolloutBucket(0), "KR", "factory-1", true);
        tally.addResult(new RolloutBucket(50_000), "KR", "factory-1", false);
        tally.addResult(new RolloutBucket(500_000), "KR", "factory-1", true);
        tally.addPending(new RolloutBucket(1), "KR", "factory-1");
        tally.addPending(new RolloutBucket(500_001), "KR", "factory-1");

        assertThat(tally.stageCount()).isEqualTo(2);
        assertThat(tally.resultsAt(1)).isEqualTo(new StageResults(1, 0));
        assertThat(tally.resultsAt(2)).isEqualTo(new StageResults(0, 1));
        assertThat(tally.inProgressAt(1)).isEqualTo(1);
        assertThat(tally.inProgressAt(2)).isZero();
        assertThat(tally.waiting()).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({
        // 성공률 80% < 90%
        "8, 2, 60",
        // 보고 9건 < 10건
        "9, 0, 60",
        // 대기 59분 < 60분
        "10, 0, 59"
    })
    @DisplayName("#193: 자동 승격 조건을 하나라도 충족하지 못하면 머문다")
    void staysWhenAnyAutoPromotionConditionIsUnmet(long succeeded, long failed, long elapsedMinutes) {
        CampaignRollout rollout = new CampaignRollout(autoPromotion(), KR_100_OF_1000, START);

        assertThat(rollout.judge(new StageResults(succeeded, failed), START.plus(Duration.ofMinutes(elapsedMinutes))))
                .isEqualTo(RolloutJudgement.STAY);
    }

    @Test
    @DisplayName("#193: 자동 승격 조건을 모두 충족하면 승격한다")
    void promotesWhenAllAutoPromotionConditionsAreMet() {
        CampaignRollout rollout = new CampaignRollout(autoPromotion(), KR_100_OF_1000, START);

        assertThat(rollout.judge(new StageResults(9, 1), START.plus(Duration.ofMinutes(60))))
                .isEqualTo(RolloutJudgement.PROMOTE);
    }

    @Test
    @DisplayName("#193: 자동 승격만 있으면 최소 대기 시간이 지나고 다음 단계가 남았을 때만 자동 판정 대상이다")
    void isAutoJudgedForAutoPromotionAfterWait() {
        // 대기 60분
        CampaignRollout rollout = new CampaignRollout(autoPromotion(), KR_100_OF_1000, START);

        assertThat(rollout.isAutoJudged(START.plus(Duration.ofMinutes(59)))).isFalse();
        assertThat(rollout.isAutoJudged(START.plus(Duration.ofMinutes(60)))).isTrue();

        rollout.startNextStage(KR_100_OF_1000, START);
        rollout.startNextStage(KR_100_OF_1000, START);
        assertThat(rollout.isAutoJudged(START.plus(Duration.ofMinutes(60)))).isFalse();
    }

    @Test
    @DisplayName("#193: 자동 중단 기준이 있으면 수동 승격이어도, 대기 시간 전이어도 자동 판정 대상이다")
    void isAutoJudgedWithAutoHalt() {
        RolloutPolicy policy = RolloutPolicyFixture.judgedBy(null, new AutoHaltCondition(20, 10));
        CampaignRollout rollout = new CampaignRollout(policy, KR_100_OF_1000, START);

        assertThat(rollout.isAutoJudged(START)).isTrue();
        assertThat(new CampaignRollout(RolloutPolicyFixture.ratio(), KR_100_OF_1000, START).isAutoJudged(START))
                .isFalse();
    }

    @Test
    @DisplayName("#193: 수동 승격이면 결과가 좋아도 머문다")
    void staysWhenManual() {
        CampaignRollout rollout = new CampaignRollout(RolloutPolicyFixture.ratio(), KR_100_OF_1000, START);

        assertThat(rollout.judge(new StageResults(100, 0), PROMOTED_AT)).isEqualTo(RolloutJudgement.STAY);
    }

    @Test
    @DisplayName("#193: 마지막 단계에서는 자동 승격 조건을 충족해도 머문다")
    void staysAtLastStage() {
        CampaignRollout rollout = new CampaignRollout(autoPromotion(), KR_100_OF_1000, START);
        rollout.startNextStage(KR_100_OF_1000, START);
        rollout.startNextStage(KR_100_OF_1000, START);

        assertThat(rollout.judge(new StageResults(10, 0), PROMOTED_AT)).isEqualTo(RolloutJudgement.STAY);
    }

    @Test
    @DisplayName("#193: 자동 승격 조건을 충족해도 실패율이 자동 중단 기준을 넘으면 중단이 먼저다")
    void haltsBeforePromoting() {
        // 성공률 70% ≥ 50% 라 승격 조건은 충족하지만 실패율 30% > 20%
        RolloutPolicy policy =
                RolloutPolicyFixture.judgedBy(new AutoPromotionCondition(50, 10, 0), new AutoHaltCondition(20, 10));
        CampaignRollout rollout = new CampaignRollout(policy, KR_100_OF_1000, START);

        assertThat(rollout.judge(new StageResults(7, 3), START)).isEqualTo(RolloutJudgement.HALT);
    }

    @Test
    @DisplayName("#193: 자동 중단은 수동 승격 캠페인과 마지막 단계에도 적용한다")
    void haltsRegardlessOfPromotionModeAndStage() {
        RolloutPolicy policy = RolloutPolicyFixture.judgedBy(null, new AutoHaltCondition(20, 10));
        CampaignRollout rollout = new CampaignRollout(policy, KR_100_OF_1000, START);
        rollout.startNextStage(KR_100_OF_1000, START);
        rollout.startNextStage(KR_100_OF_1000, START);

        assertThat(rollout.judge(new StageResults(7, 3), START)).isEqualTo(RolloutJudgement.HALT);
    }

    @ParameterizedTest
    @CsvSource({
        // 실패율이 기준과 같은 20% 면 넘지 않았다
        "8, 2",
        // 보고 9건 < 10건이면 모두 실패여도 판정하지 않는다
        "0, 9"
    })
    @DisplayName("#193: 실패율이 기준을 넘지 않았거나 보고가 모자라면 중단하지 않는다")
    void doesNotHaltWithinLimitOrWithoutEnoughReports(long succeeded, long failed) {
        RolloutPolicy policy = RolloutPolicyFixture.judgedBy(null, new AutoHaltCondition(20, 10));
        CampaignRollout rollout = new CampaignRollout(policy, KR_100_OF_1000, START);

        assertThat(rollout.judge(new StageResults(succeeded, failed), START)).isEqualTo(RolloutJudgement.STAY);
    }

    private static OptionalInt stageOf(
            CampaignRollout rollout, RolloutBucket bucket, String region, String factory, StageAudience audience) {
        return rollout.tally(audience).stageOf(bucket, region, factory);
    }

    private static RolloutPolicy autoPromotion() {
        return RolloutPolicyFixture.autoPromoting(new AutoPromotionCondition(90, 10, 60));
    }

    private static RolloutPolicy regionPriority(List<Integer> percents) {
        return new RolloutPolicy(
                new RolloutSelection(RolloutSelectionMethod.REGION_PRIORITY, Set.of("KR")),
                new RolloutStages(percents),
                new RolloutPromotion(RolloutPromotionMode.MANUAL, null),
                null);
    }
}
