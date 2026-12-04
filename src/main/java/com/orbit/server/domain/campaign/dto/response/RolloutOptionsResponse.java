package com.orbit.server.domain.campaign.dto.response;

import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotionMode;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelectionMethod;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStages;
import java.util.List;

/**
 * 캠페인 등록 화면이 카나리 정책 선택지를 하드코딩하지 않도록 내려주는 선택지·값 범위·기본값. (#161)
 *
 * <p>범위는 도메인 값 객체의 검증 규칙을 그대로 싣는다. 기본값은 화면이 처음 채워 둘 제안값일 뿐 서버가 빠진 값을 기본값으로 채우지는 않으므로
 * 도메인이 아닌 이 응답에 둔다.
 *
 * @param selections 지원하는 선정 방식
 * @param promotions 지원하는 승격 방식
 * @param stageCount 단계 수 범위와 기본 단계 수
 * @param stagePercent 단계 누적 비율(%) 범위. 엄격 증가, 마지막 100
 * @param defaultStages 단계 수별 기본 누적 비율
 * @param defaultPromotion 기본 승격 방식
 * @param autoPromotion 자동 승격 조건의 값 범위와 기본값
 * @param autoHalt 자동 중단 기준의 값 범위와 기본값. 자동 중단은 기본으로 쓰지 않는다
 */
public record RolloutOptionsResponse(
        List<RolloutSelectionMethod> selections,
        List<RolloutPromotionMode> promotions,
        NumberOption stageCount,
        NumberOption stagePercent,
        List<DefaultStages> defaultStages,
        RolloutPromotionMode defaultPromotion,
        AutoPromotionOptions autoPromotion,
        AutoHaltOptions autoHalt) {

    private static final RolloutOptionsResponse CURRENT = new RolloutOptionsResponse(
            List.of(RolloutSelectionMethod.values()),
            List.of(RolloutPromotionMode.values()),
            new NumberOption(
                    RolloutStages.MIN_STAGE_COUNT, RolloutStages.MAX_STAGE_COUNT, RolloutStages.MIN_STAGE_COUNT),
            new NumberOption(RolloutStages.MIN_PERCENT, RolloutStages.FULL_PERCENT, null),
            List.of(
                    new DefaultStages(3, List.of(1, 10, 100)),
                    new DefaultStages(4, List.of(1, 10, 50, 100)),
                    new DefaultStages(5, List.of(1, 5, 20, 50, 100))),
            RolloutPromotionMode.MANUAL,
            new AutoPromotionOptions(
                    new NumberOption(
                            AutoPromotionCondition.MIN_SUCCESS_RATE, AutoPromotionCondition.MAX_SUCCESS_RATE, 95),
                    new NumberOption(AutoPromotionCondition.MIN_REPORT_COUNT, null, 10),
                    new NumberOption(AutoPromotionCondition.MIN_WAIT_MINUTES, null, 60)),
            new AutoHaltOptions(
                    new NumberOption(AutoHaltCondition.MIN_FAILURE_RATE, AutoHaltCondition.MAX_FAILURE_RATE, 5),
                    new NumberOption(AutoHaltCondition.MIN_REPORT_COUNT, null, 10)));

    /**
     * 정수 입력값의 범위와 기본값.
     *
     * @param min 최솟값(포함)
     * @param max 최댓값(포함). 상한이 없으면 없다
     * @param defaultValue 기본값. 기본값이 없으면 없다
     */
    public record NumberOption(int min, Integer max, Integer defaultValue) {}

    /**
     * @param stageCount 단계 수
     * @param stages 그 단계 수의 기본 누적 비율(%)
     */
    public record DefaultStages(int stageCount, List<Integer> stages) {}

    /**
     * @param minSuccessRate 최소 성공률(%)
     * @param minReportCount 최소 결과 보고 수
     * @param minWaitMinutes 단계 시작 뒤 최소 대기 시간(분)
     */
    public record AutoPromotionOptions(
            NumberOption minSuccessRate, NumberOption minReportCount, NumberOption minWaitMinutes) {}

    /**
     * @param maxFailureRate 최대 실패율(%)
     * @param minReportCount 판정에 필요한 최소 결과 보고 수
     */
    public record AutoHaltOptions(NumberOption maxFailureRate, NumberOption minReportCount) {}

    /**
     * @return 지금 서버가 지원하는 카나리 정책 선택지
     */
    public static RolloutOptionsResponse current() {
        return CURRENT;
    }
}
