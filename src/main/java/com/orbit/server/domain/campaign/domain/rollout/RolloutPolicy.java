package com.orbit.server.domain.campaign.domain.rollout;

import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutSelector;
import com.orbit.server.global.error.InvalidValueException;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 관리자가 캠페인마다 고른 카나리 정책. 선정 방식·단계·승격 방식·자동 중단 기준으로 이뤄진다. (#161)
 *
 * <p>진행 상태(현재 단계)는 정책과 바뀌는 이유가 달라 {@link CampaignRollout} 에 따로 둔다.
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RolloutPolicy {

    @Embedded
    private RolloutSelection selection;

    @Embedded
    private RolloutStages stages;

    @Embedded
    private RolloutPromotion promotion;

    // 자동 중단을 쓰지 않으면 null. Lombok 대신 직접 만든 getAutoHalt() 로 읽는다
    @Embedded
    private AutoHaltCondition autoHalt;

    /**
     * @param selection 선정 방식. null 불가
     * @param stages 단계별 누적 비율. null 불가
     * @param promotion 승격 방식. null 불가
     * @param autoHalt 자동 중단 기준. null 이면 자동 중단을 쓰지 않는다
     */
    public RolloutPolicy(
            RolloutSelection selection, RolloutStages stages, RolloutPromotion promotion, AutoHaltCondition autoHalt) {
        this.selection = Objects.requireNonNull(selection, "selection");
        this.stages = Objects.requireNonNull(stages, "stages");
        this.promotion = Objects.requireNonNull(promotion, "promotion");
        this.autoHalt = autoHalt;
    }

    /**
     * 진행 중에 바꿀 수 있는 부분(단계 비율·승격 방식·자동 중단 기준)을 바꾼다. 선정 방식은 바꾸면 이미 포함된 차량이 달라지므로 그대로
     * 둔다. (#161)
     *
     * @param changedStages 바꾼 단계 비율. null 불가
     * @param changedPromotion 바꾼 승격 방식. null 불가
     * @param changedAutoHalt 바꾼 자동 중단 기준. null 이면 자동 중단을 쓰지 않는다
     * @param currentStage 현재 단계. 이미 시작한 단계의 비율은 바꿀 수 없다
     * @throws InvalidValueException 단계 수가 다르거나 이미 시작한 단계의 비율이 다른 경우
     */
    void change(
            RolloutStages changedStages,
            RolloutPromotion changedPromotion,
            AutoHaltCondition changedAutoHalt,
            int currentStage) {
        Objects.requireNonNull(changedStages, "changedStages");
        Objects.requireNonNull(changedPromotion, "changedPromotion");
        stages.requireChangeableTo(changedStages, currentStage);
        this.stages = changedStages;
        this.promotion = changedPromotion;
        this.autoHalt = changedAutoHalt;
    }

    /** {@link RolloutSelection#requirePrioritiesWithin} 와 같다. 캠페인이 선정 방식 내부를 몰라도 되게 둔다. */
    public void requirePrioritiesWithin(Set<String> targetRegions, Set<String> targetFactories) {
        selection.requirePrioritiesWithin(targetRegions, targetFactories);
    }

    /** {@link RolloutSelection#selector} 와 같다. 진행 상태가 선정 방식 내부를 몰라도 되게 둔다. */
    public RolloutSelector selector() {
        return selection.selector();
    }

    /** {@link RolloutStages#cumulativePercentAt} 와 같다. */
    public int cumulativePercentAt(int stage) {
        return stages.cumulativePercentAt(stage);
    }

    /** {@link RolloutStages#isLast} 와 같다. */
    public boolean isLastStage(int stage) {
        return stages.isLast(stage);
    }

    /** {@link RolloutStages#contains} 와 같다. */
    public boolean hasStage(int stage) {
        return stages.contains(stage);
    }

    /**
     * @return 자동 중단 기준. 자동 중단을 쓰지 않으면 빈 값
     */
    public Optional<AutoHaltCondition> getAutoHalt() {
        return Optional.ofNullable(autoHalt);
    }
}
