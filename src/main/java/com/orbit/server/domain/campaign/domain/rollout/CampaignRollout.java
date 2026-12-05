package com.orbit.server.domain.campaign.domain.rollout;

import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageCutoffs;
import com.orbit.server.global.error.InvalidValueException;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 캠페인의 카나리 정책과 진행 상태. 현재 단계는 1 부터 센다.
 *
 * <p>상태 변경과 단계 승격을 한 행에서 조건부로 갱신할 수 있도록 별도 테이블이 아닌 캠페인 행의 컬럼에 둔다. (#161)
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CampaignRollout {

    private static final int FIRST_STAGE = 1;
    // 결과와 무관하게 대기 시간만 볼 때 쓴다
    private static final StageResults NO_RESULTS = new StageResults(0, 0);

    @Embedded
    private RolloutPolicy policy;

    // 정책 없는 캠페인을 읽으면 Hibernate 가 NULL 로 채우므로 래퍼 타입으로 두고 getCurrentStage() 로 읽는다
    @Column(name = "rollout_current_stage")
    private Integer currentStage;

    // 자동 승격의 최소 대기 시간을 이 시각부터 잰다
    @Column(name = "rollout_stage_started_at")
    private Instant stageStartedAt;

    // 현재 단계에 포함되는 차량의 버킷 경계. 단계가 시작될 때 계산해 두고 체크인은 비교만 한다 (#190).
    // 판정은 includes() 로만 하도록 getter 를 두지 않는다
    @Getter(AccessLevel.NONE)
    @Embedded
    private StageCutoffs cutoffs;

    // 직전 단계의 버킷 경계. 첫 단계면 null. 현재 단계에 "새로" 포함된 차량을 정확히 가르려고 승격할 때 남긴다 (#192).
    // 다시 계산하면 단계 사이에 대상 수가 바뀐 만큼 이전 단계 차량의 결과가 현재 단계로 섞여 자동 승격(#193)이 앞당겨질 수 있다
    @Getter(AccessLevel.NONE)
    @Embedded
    @AttributeOverride(name = "priorityCutoff", column = @Column(name = "rollout_previous_priority_cutoff"))
    @AttributeOverride(name = "generalCutoff", column = @Column(name = "rollout_previous_general_cutoff"))
    private StageCutoffs previousCutoffs;

    /**
     * 첫 단계부터 시작하는 카나리 진행을 만든다.
     *
     * @param policy 카나리 정책. null 불가
     * @param firstStageAudience 첫 단계 시작 때 센 대상 수. null 불가
     * @param firstStageStartedAt 첫 단계 시작 시각. null 불가
     */
    public CampaignRollout(RolloutPolicy policy, StageAudience firstStageAudience, Instant firstStageStartedAt) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.stageStartedAt = Objects.requireNonNull(firstStageStartedAt, "firstStageStartedAt");
        this.currentStage = FIRST_STAGE;
        this.cutoffs = cutoffsAt(FIRST_STAGE, Objects.requireNonNull(firstStageAudience, "firstStageAudience"));
    }

    /**
     * Hibernate 가 정책 없는 캠페인을 읽을 때 채운 빈 객체인지 판정한다.
     *
     * <p>Hibernate 는 컬렉션을 가진 embeddable 을 컬럼이 모두 NULL 이어도 null 이 아닌 빈 객체로 채운다. 진행 시각은 정책이 있으면
     * 항상 있으므로 이것으로 구분한다.
     *
     * @return 빈 객체면 true
     */
    public boolean isEmpty() {
        return stageStartedAt == null;
    }

    /**
     * @return 현재 단계. 1 부터 센다
     */
    public int getCurrentStage() {
        return currentStage;
    }

    /**
     * @return 다음 단계가 있으면 true. 마지막 단계면 false
     */
    public boolean hasNextStage() {
        return !policy.isLastStage(currentStage);
    }

    /**
     * 다음 단계를 시작한다. 승격(#191)이 승격 조건을 확인한 뒤 부른다.
     *
     * <p>새 경계는 이전 단계보다 낮아지지 않는다. 단계 사이에 차량이 등록돼 대상 수가 바뀌어도 이미 포함된 차량은 그대로 포함된다.
     *
     * @param audience 이 단계 시작 때 센 대상 수. null 불가
     * @param startedAt 단계 시작 시각. null 불가
     * @throws IllegalStateException 마지막 단계인 경우. 호출하는 쪽이 {@link #hasNextStage} 로 먼저 확인한다
     */
    public void startNextStage(StageAudience audience, Instant startedAt) {
        Objects.requireNonNull(audience, "audience");
        Objects.requireNonNull(startedAt, "startedAt");
        if (!hasNextStage()) {
            throw new IllegalStateException("마지막 카나리 단계라 다음 단계가 없습니다: " + currentStage);
        }
        int nextStage = currentStage + 1;
        this.previousCutoffs = currentCutoffs();
        this.cutoffs = cutoffsAt(nextStage, audience).atLeast(previousCutoffs);
        this.currentStage = nextStage;
        this.stageStartedAt = startedAt;
    }

    /**
     * 아직 시작하지 않은 단계의 비율과 승격 방식·자동 중단 기준을 바꾼다. 선정 방식·단계 수·이미 시작한 단계의 비율은 바꿀 수 없다. (#161)
     *
     * <p>현재 단계의 경계는 그대로 두므로 이미 포함된 차량은 그대로 포함된다. 바꾼 비율은 다음 승격에서 경계를 계산할 때 쓴다.
     *
     * @param changedStages 바꾼 단계 비율. null 불가
     * @param changedPromotion 바꾼 승격 방식. null 불가
     * @param changedAutoHalt 바꾼 자동 중단 기준. null 이면 자동 중단을 쓰지 않는다
     * @throws InvalidValueException 단계 수가 다르거나 이미 시작한 단계의 비율이 다른 경우
     */
    public void changePolicy(
            RolloutStages changedStages, RolloutPromotion changedPromotion, AutoHaltCondition changedAutoHalt) {
        policy.change(changedStages, changedPromotion, changedAutoHalt, currentStage);
    }

    /**
     * 차량이 현재 단계에 포함되는지 판정한다. 비율 방식이면 우선 값 컬렉션을 읽지 않는다.
     *
     * @param bucket 이 캠페인에서 차량의 버킷
     * @param region 차량의 지역
     * @param factory 차량의 생산 공장
     * @return 현재 단계에 포함되면 true
     */
    public boolean includes(RolloutBucket bucket, String region, String factory) {
        boolean prioritized = policy.selector().prioritizes(region, factory);
        return currentCutoffs().includes(bucket, prioritized);
    }

    /**
     * 차량을 처음 포함된 단계에 세는 집계를 만든다. 단계별 진행 현황과 자동 승격 판정(#193)이 "단계에 새로 포함된 차량"을 가르는 데 쓴다.
     * (#192)
     *
     * <p>현재 단계와 직전 단계는 저장한 경계로 판정하므로 현재 단계에 새로 포함된 차량은 정확하다. 그보다 앞 단계는 경계를 저장하지 않아
     * 지금 센 대상 수로 다시 계산한다. (#161 은 단계 이력을 두지 않기로 했다) 비율 방식은 경계가 대상 수와 무관해 정확하고, 우선 방식은 단계
     * 사이에 대상 수가 바뀐 만큼 앞 단계끼리 경계 근처 차량이 섞이는 근삿값이다.
     *
     * <p>직전 경계를 남기기 전 코드가 승격한 캠페인은 직전 단계도 다시 계산한다.
     *
     * @param audience 지금 센 대상 수. 저장하지 않은 앞 단계의 경계를 다시 계산하는 데 쓴다. null 불가
     * @return 1 단계부터 현재 단계까지 세는 빈 집계
     */
    public RolloutStageTally tally(StageAudience audience) {
        Objects.requireNonNull(audience, "audience");
        List<StageCutoffs> cutoffsByStage = new ArrayList<>();
        for (int stage = FIRST_STAGE; stage < currentStage; stage++) {
            cutoffsByStage.add(cutoffsAt(stage, audience));
        }
        if (previousCutoffs != null) {
            cutoffsByStage.set(currentStage - 2, previousCutoffs);
        }
        cutoffsByStage.add(currentCutoffs());
        return new RolloutStageTally(policy.selector(), cutoffsByStage);
    }

    /**
     * 현재 단계의 자동 승격 조건 충족 정도를 계산한다. 진행 현황과 자동 승격(#193)이 같은 기준을 쓰도록 둔다. (#192)
     *
     * @param currentStageResults 현재 단계에 새로 포함된 차량의 결과 수. null 불가
     * @param now 판정 시각. null 불가
     * @return 충족 정도. 수동 승격이면 빈 값. 적용 기간 시작 전이라 단계가 아직 시작되지 않았으면 지난 시간은 0 이다
     */
    public Optional<AutoPromotionProgress> autoPromotionProgress(StageResults currentStageResults, Instant now) {
        Objects.requireNonNull(currentStageResults, "currentStageResults");
        Objects.requireNonNull(now, "now");
        Duration elapsed = now.isAfter(stageStartedAt) ? Duration.between(stageStartedAt, now) : Duration.ZERO;
        return policy.getPromotion()
                .getAutoCondition()
                .map(condition -> new AutoPromotionProgress(condition, currentStageResults, elapsed));
    }

    /**
     * 자동 판정으로 바뀔 수 있는 진행 상태인지 본다. 스케줄러(#193)가 판정할 캠페인을 고르는 데 쓴다.
     *
     * <p>자동 승격만 있는 캠페인은 최소 대기 시간이 지나기 전에는 결과가 어떻든 머문다. 그동안은 결과 보고를 읽지 않도록 뺀다.
     *
     * @param now 판정 시각. null 불가
     * @return 자동 중단 기준이 있거나, 자동 승격이고 최소 대기 시간이 지났으며 다음 단계가 남아 있으면 true
     */
    // 컬럼만으로 결론이 나는 조건을 먼저 봐서, 필요할 때만 단계 컬렉션(hasNextStage)을 읽는다
    public boolean isAutoJudged(Instant now) {
        if (policy.getAutoHalt().isPresent()) {
            return true;
        }
        return autoPromotionProgress(NO_RESULTS, now)
                        .filter(AutoPromotionProgress::waitMet)
                        .isPresent()
                && hasNextStage();
    }

    /**
     * 현재 단계를 자동 판정한다. 스케줄러(#193)가 주기적으로 묻는다.
     *
     * <p>자동 중단을 자동 승격보다 먼저 본다. 실패율이 기준을 넘은 단계는 성공률 조건을 함께 충족하더라도 넓히지 않는다. 자동 중단은 승격
     * 방식과 관계없이 기준을 입력한 캠페인에 적용하고, 마지막 단계에서도 본다. 자동 승격 조건을 충족하지 못하면 시간이 얼마나 지나든 머문다.
     * (#161)
     *
     * @param currentStageResults 현재 단계에 새로 포함된 차량의 결과 수. null 불가
     * @param now 판정 시각. null 불가
     * @return 판정 결론
     */
    public RolloutJudgement judge(StageResults currentStageResults, Instant now) {
        Objects.requireNonNull(currentStageResults, "currentStageResults");
        boolean halts = policy.getAutoHalt()
                .filter(condition -> condition.exceededBy(currentStageResults))
                .isPresent();
        if (halts) {
            return RolloutJudgement.HALT;
        }
        boolean promotes = hasNextStage()
                && autoPromotionProgress(currentStageResults, now)
                        .filter(AutoPromotionProgress::satisfied)
                        .isPresent();
        return promotes ? RolloutJudgement.PROMOTE : RolloutJudgement.STAY;
    }

    private StageCutoffs cutoffsAt(int stage, StageAudience audience) {
        return policy.selector().cutoffsFor(policy.cumulativePercentAt(stage), audience);
    }

    // 경계 컬럼이 생기기 전 코드(#189)가 롤링 배포 중에 만든 캠페인은 경계가 없다. 체크인이 실패하지 않도록 현재 단계 비율로 판정한다.
    // 그 전에 만든 캠페인은 마이그레이션이 같은 값으로 채운다
    private StageCutoffs currentCutoffs() {
        if (cutoffs != null) {
            return cutoffs;
        }
        return StageCutoffs.uniform(policy.cumulativePercentAt(currentStage));
    }
}
