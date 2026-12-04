package com.orbit.server.domain.campaign.domain.rollout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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

    private static RolloutPolicy regionPriority(List<Integer> percents) {
        return new RolloutPolicy(
                new RolloutSelection(RolloutSelectionMethod.REGION_PRIORITY, Set.of("KR")),
                new RolloutStages(percents),
                new RolloutPromotion(RolloutPromotionMode.MANUAL, null),
                null);
    }
}
