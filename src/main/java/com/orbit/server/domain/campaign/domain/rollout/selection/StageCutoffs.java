package com.orbit.server.domain.campaign.domain.rollout.selection;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * 카나리 현재 단계에 포함되는 차량의 버킷 경계. 버킷({@link RolloutBucket})이 경계보다 작은 차량이 포함된다. 우선 그룹 차량과 나머지 차량의
 * 경계를 따로 둔다. (#190)
 *
 * <p>단계가 시작될 때 한 번 계산해 저장하고, 체크인은 버킷과 비교만 한다. 대상 수가 아니라 경계를 저장하는 이유는 단계 사이에 차량이
 * 등록돼 대상 수가 바뀌어도 이미 포함된 차량이 빠지지 않게 {@link #atLeast} 로 경계를 낮추지 않기 위해서다.
 *
 * @param priorityCutoff 우선 그룹 차량의 경계. 0 이상 {@link RolloutBucket#SIZE} 이하
 * @param generalCutoff 나머지 차량의 경계. 0 이상 {@link RolloutBucket#SIZE} 이하
 */
@Embeddable
public record StageCutoffs(
        @Column(name = "rollout_priority_cutoff") int priorityCutoff,
        @Column(name = "rollout_general_cutoff") int generalCutoff) {

    // RolloutStages 의 비율 규칙과 같다. selection 이 rollout 을 참조하면 패키지가 순환하므로 따로 둔다
    private static final int MIN_PERCENT = 1;
    private static final int FULL_PERCENT = 100;
    private static final int BUCKETS_PER_PERCENT = RolloutBucket.SIZE / FULL_PERCENT;

    public StageCutoffs {
        requireCutoff(priorityCutoff);
        requireCutoff(generalCutoff);
    }

    /**
     * 모든 차량을 같은 순서로 채우는 경계. 비율 선정 방식에 쓴다.
     *
     * @param cumulativePercent 단계의 누적 비율(%). 1~100
     * @return 우선 그룹과 나머지가 같은 경계
     */
    public static StageCutoffs uniform(int cumulativePercent) {
        requirePercent(cumulativePercent);
        int cutoff = cumulativePercent * BUCKETS_PER_PERCENT;
        return new StageCutoffs(cutoff, cutoff);
    }

    /**
     * 우선 그룹을 먼저 채우고 나머지를 채우는 경계. 단계 비율은 우선 그룹이 아니라 대상 전체 중 비율이다.
     *
     * <p>예: 대상 1000대, 우선 그룹 100대일 때 5% 단계는 50대를 모두 우선 그룹에서, 30% 단계는 우선 그룹 100대와 나머지 900대 중
     * 200대를 채운다. 버킷은 해시라 실제 대수는 이 값의 근삿값이다.
     *
     * @param cumulativePercent 단계의 누적 비율(%). 1~100
     * @param audience 단계 시작 때 센 대상 수
     * @return 우선 그룹과 나머지의 경계. 우선 그룹 차량이 없으면 {@link #uniform} 과 같다
     */
    public static StageCutoffs prioritized(int cumulativePercent, StageAudience audience) {
        requirePercent(cumulativePercent);
        long total = audience.totalCount();
        long priority = audience.priorityCount();
        if (priority == 0) {
            // 셀 차량이 없으면 그룹 크기로 나눌 수 없다. 우선 그룹을 전체로 두면 단계 시작 뒤 등록한 우선 차량이 모두 받고, 경계는 낮추지
            // 않아 이후 단계에서도 바로잡히지 않는다. 그래서 단계 비율만큼만 받게 비율 방식으로 둔다. 대상이 없는 경우도 여기에 든다
            return uniform(cumulativePercent);
        }
        // 정수로 계산하도록 대수에 100 을 곱한 채로 비교한다. 대상 수 × 비율 = 이번 단계까지 받을 대수 × 100
        long scaledTarget = total * cumulativePercent;
        long scaledPriority = priority * FULL_PERCENT;
        return new StageCutoffs(
                priorityCutoff(scaledTarget, scaledPriority),
                generalCutoff(scaledTarget, total * FULL_PERCENT, scaledPriority));
    }

    /**
     * 이전 단계보다 낮아지지 않게 맞춘 경계. 한 번 포함된 차량은 이후 단계에서도 포함된다.
     *
     * @param previous 이전 단계의 경계
     * @return 우선 그룹과 나머지 각각 둘 중 큰 경계
     */
    public StageCutoffs atLeast(StageCutoffs previous) {
        return new StageCutoffs(
                Math.max(priorityCutoff, previous.priorityCutoff), Math.max(generalCutoff, previous.generalCutoff));
    }

    /**
     * @param bucket 차량의 버킷
     * @param prioritized 차량이 우선 그룹이면 true
     * @return 이 단계에 포함되면 true
     */
    public boolean includes(RolloutBucket bucket, boolean prioritized) {
        return bucket.value() < (prioritized ? priorityCutoff : generalCutoff);
    }

    // 받을 대수가 우선 그룹보다 많으면 우선 그룹 전체다
    private static int priorityCutoff(long scaledTarget, long scaledPriority) {
        if (scaledTarget >= scaledPriority) {
            return RolloutBucket.SIZE;
        }
        return (int) Math.ceilDiv(scaledTarget * RolloutBucket.SIZE, scaledPriority);
    }

    // 우선 그룹을 채우고 남은 대수를 나머지 차량 중 비율로 바꾼다. 우선 그룹을 다 못 채우면 나머지는 받지 않는다
    private static int generalCutoff(long scaledTarget, long scaledTotal, long scaledPriority) {
        long scaledRemaining = scaledTarget - scaledPriority;
        if (scaledRemaining <= 0) {
            return 0;
        }
        // 남은 대수가 있으면 나머지 차량이 우선 그룹 밖에 있다는 뜻이라 분모는 0 이 아니다
        return (int) Math.ceilDiv(scaledRemaining * RolloutBucket.SIZE, scaledTotal - scaledPriority);
    }

    private static void requirePercent(int percent) {
        if (percent < MIN_PERCENT || percent > FULL_PERCENT) {
            throw new IllegalArgumentException("단계 비율은 " + MIN_PERCENT + "~" + FULL_PERCENT + " 사이여야 합니다: " + percent);
        }
    }

    private static void requireCutoff(int cutoff) {
        if (cutoff < 0 || cutoff > RolloutBucket.SIZE) {
            throw new IllegalArgumentException("버킷 경계는 0 이상 " + RolloutBucket.SIZE + " 이하여야 합니다: " + cutoff);
        }
    }
}
