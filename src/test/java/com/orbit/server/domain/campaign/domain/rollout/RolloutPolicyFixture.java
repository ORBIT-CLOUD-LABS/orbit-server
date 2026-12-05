package com.orbit.server.domain.campaign.domain.rollout;

import java.util.List;
import java.util.Set;

/** 카나리 정책 값 자체가 아니라 정책 유무·선정 대상이 중요한 테스트에서 쓰는 정책. */
public final class RolloutPolicyFixture {

    private RolloutPolicyFixture() {}

    /**
     * @return 비율 선정·{@code [1, 10, 100]}·수동 승격·자동 중단 없음
     */
    public static RolloutPolicy ratio() {
        return policyOf(new RolloutSelection(RolloutSelectionMethod.RATIO, null));
    }

    /**
     * @param method 우선 선정 방식
     * @param priorityValues 우선할 지역·공장
     * @return {@link #ratio()} 와 같고 선정 방식만 우선 방식인 정책
     */
    public static RolloutPolicy prioritizing(RolloutSelectionMethod method, String... priorityValues) {
        return policyOf(new RolloutSelection(method, Set.of(priorityValues)));
    }

    /**
     * @param condition 자동 승격 조건
     * @return {@link #ratio()} 와 같고 승격 방식만 자동인 정책
     */
    public static RolloutPolicy autoPromoting(AutoPromotionCondition condition) {
        return new RolloutPolicy(
                new RolloutSelection(RolloutSelectionMethod.RATIO, null),
                new RolloutStages(List.of(1, 10, 100)),
                new RolloutPromotion(RolloutPromotionMode.AUTO, condition),
                null);
    }

    /**
     * @param autoPromotion 자동 승격 조건. null 이면 수동 승격
     * @param autoHalt 자동 중단 기준. null 이면 자동 중단 없음
     * @return {@link #ratio()} 와 같고 자동 판정 기준만 다른 정책
     */
    public static RolloutPolicy judgedBy(AutoPromotionCondition autoPromotion, AutoHaltCondition autoHalt) {
        RolloutPromotionMode mode = autoPromotion == null ? RolloutPromotionMode.MANUAL : RolloutPromotionMode.AUTO;
        return new RolloutPolicy(
                new RolloutSelection(RolloutSelectionMethod.RATIO, null),
                new RolloutStages(List.of(1, 10, 100)),
                new RolloutPromotion(mode, autoPromotion),
                autoHalt);
    }

    // 엔티티에 담기는 값이라 테스트끼리 같은 인스턴스를 나눠 쓰지 않도록 매번 새로 만든다
    private static RolloutPolicy policyOf(RolloutSelection selection) {
        return new RolloutPolicy(
                selection,
                new RolloutStages(List.of(1, 10, 100)),
                new RolloutPromotion(RolloutPromotionMode.MANUAL, null),
                null);
    }
}
