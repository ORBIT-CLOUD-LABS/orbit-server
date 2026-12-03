package com.orbit.server.domain.campaign.domain.rollout.selection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class StageCutoffsTest {

    private static final int FULL = RolloutBucket.SIZE;
    // 이슈 예시: 대상 1000대 중 울산 공장 100대를 우선한다
    private static final StageAudience ULSAN_FIRST = new StageAudience(1000, 100);

    @Test
    @DisplayName("#190: 비율 방식은 우선 그룹과 나머지가 같은 경계다")
    void uniformSharesCutoff() {
        assertThat(StageCutoffs.uniform(30)).isEqualTo(new StageCutoffs(FULL * 3 / 10, FULL * 3 / 10));
    }

    @Test
    @DisplayName("#190: 받을 대수가 우선 그룹보다 적으면 우선 그룹에서만 채운다")
    void fillsPriorityGroupFirst() {
        // 1000대의 5% = 50대 = 울산 100대의 절반
        assertThat(StageCutoffs.prioritized(5, ULSAN_FIRST)).isEqualTo(new StageCutoffs(FULL / 2, 0));
    }

    @Test
    @DisplayName("#190: 받을 대수가 우선 그룹보다 많으면 우선 그룹 전체와 나머지 일부를 채운다")
    void fillsRestAfterPriorityGroup() {
        // 1000대의 30% = 300대 = 울산 100대 + 나머지 900대 중 200대
        assertThat(StageCutoffs.prioritized(30, ULSAN_FIRST))
                .isEqualTo(new StageCutoffs(FULL, (int) Math.ceilDiv(200L * FULL, 900)));
    }

    @Test
    @DisplayName("#190: 마지막 단계(100%)는 우선 그룹과 나머지 모두 전체다")
    void lastStageIncludesEveryone() {
        assertThat(StageCutoffs.prioritized(100, ULSAN_FIRST)).isEqualTo(new StageCutoffs(FULL, FULL));
    }

    @Test
    @DisplayName("#190: 우선 그룹 차량이 없으면 나머지를 비율대로 채운다")
    void fallsBackToRatioWithoutPriorityVehicles() {
        assertThat(StageCutoffs.prioritized(30, new StageAudience(1000, 0)))
                .isEqualTo(new StageCutoffs(FULL, FULL * 3 / 10));
    }

    @Test
    @DisplayName("#190: 대상 차량이 없으면 비율 방식과 같다")
    void fallsBackToUniformWithoutVehicles() {
        assertThat(StageCutoffs.prioritized(30, new StageAudience(0, 0))).isEqualTo(StageCutoffs.uniform(30));
    }

    @Test
    @DisplayName("#190: 모든 대상이 우선 그룹이면 비율대로 우선 그룹을 채운다")
    void fillsPriorityGroupWhenEveryoneIsPrioritized() {
        assertThat(StageCutoffs.prioritized(30, new StageAudience(1000, 1000)))
                .isEqualTo(new StageCutoffs(FULL * 3 / 10, 0));
    }

    @Test
    @DisplayName("#190: 다음 단계 경계는 이전 단계보다 낮아지지 않는다")
    void neverLowersCutoff() {
        // 단계 사이에 울산 차량이 늘어 다시 계산한 우선 그룹 경계가 이전보다 낮아진 경우
        StageCutoffs previous = new StageCutoffs(FULL / 2, 0);
        StageCutoffs recalculated = new StageCutoffs(FULL * 3 / 10, FULL / 10);

        assertThat(recalculated.atLeast(previous)).isEqualTo(new StageCutoffs(FULL / 2, FULL / 10));
    }

    @ParameterizedTest
    @CsvSource({"499999, true, true", "500000, true, false", "0, false, false"})
    @DisplayName("#190: 버킷이 해당 그룹의 경계보다 작으면 포함한다")
    void includesBucketBelowCutoff(int bucket, boolean prioritized, boolean included) {
        StageCutoffs cutoffs = new StageCutoffs(FULL / 2, 0);

        assertThat(cutoffs.includes(new RolloutBucket(bucket), prioritized)).isEqualTo(included);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 101})
    @DisplayName("#190: 단계 비율이 1~100 밖이면 거부한다")
    void rejectsPercentOutOfRange(int percent) {
        assertThatThrownBy(() -> StageCutoffs.uniform(percent)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"-1, 0", "0, " + (RolloutBucket.SIZE + 1)})
    @DisplayName("#190: 경계가 버킷 범위 밖이면 거부한다")
    void rejectsCutoffOutOfRange(int priorityCutoff, int generalCutoff) {
        assertThatThrownBy(() -> new StageCutoffs(priorityCutoff, generalCutoff))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"-1, 0", "10, 11", "10, -1"})
    @DisplayName("#190: 대상 수가 음수이거나 우선 그룹이 대상보다 크면 거부한다")
    void rejectsInvalidAudience(long total, long priority) {
        assertThatThrownBy(() -> new StageAudience(total, priority)).isInstanceOf(IllegalArgumentException.class);
    }
}
