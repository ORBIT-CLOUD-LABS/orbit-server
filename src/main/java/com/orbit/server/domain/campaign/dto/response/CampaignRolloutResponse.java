package com.orbit.server.domain.campaign.dto.response;

import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotionMode;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelectionMethod;
import com.orbit.server.domain.campaign.dto.result.CampaignRolloutDetail;
import java.time.Instant;
import java.util.List;

/**
 * 캠페인 카나리 정책과 진행 상태. 등록 요청의 {@code rollout} 과 같은 모양에 현재 단계·단계 시작 시각을 더한다.
 *
 * @param selection 선정 방식
 * @param priorityValues 우선할 지역·공장. 이름 순서. 비율 방식이면 비어 있다
 * @param stages 단계별 누적 비율(%)
 * @param promotion 승격 방식
 * @param autoPromotion 자동 승격 조건. 수동 승격이면 없다
 * @param autoHalt 자동 중단 기준. 자동 중단을 쓰지 않으면 없다
 * @param currentStage 현재 단계. 1 부터 센다
 * @param stageStartedAt 현재 단계 시작 시각
 */
public record CampaignRolloutResponse(
        RolloutSelectionMethod selection,
        List<String> priorityValues,
        List<Integer> stages,
        RolloutPromotionMode promotion,
        AutoPromotion autoPromotion,
        AutoHalt autoHalt,
        int currentStage,
        Instant stageStartedAt) {

    /**
     * @param minSuccessRate 최소 성공률(%)
     * @param minReportCount 최소 결과 보고 수
     * @param minWaitMinutes 단계 시작 뒤 최소 대기 시간(분)
     */
    public record AutoPromotion(int minSuccessRate, int minReportCount, int minWaitMinutes) {

        static AutoPromotion from(AutoPromotionCondition condition) {
            return condition == null
                    ? null
                    : new AutoPromotion(
                            condition.minSuccessRate(), condition.minReportCount(), condition.minWaitMinutes());
        }
    }

    /**
     * @param maxFailureRate 최대 실패율(%)
     * @param minReportCount 판정에 필요한 최소 결과 보고 수
     */
    public record AutoHalt(int maxFailureRate, int minReportCount) {

        static AutoHalt from(AutoHaltCondition condition) {
            return condition == null ? null : new AutoHalt(condition.maxFailureRate(), condition.minReportCount());
        }
    }

    static CampaignRolloutResponse from(CampaignRolloutDetail rollout) {
        if (rollout == null) {
            return null;
        }
        return new CampaignRolloutResponse(
                rollout.selection(),
                rollout.priorityValues(),
                rollout.stages(),
                rollout.promotion(),
                AutoPromotion.from(rollout.autoPromotion()),
                AutoHalt.from(rollout.autoHalt()),
                rollout.currentStage(),
                rollout.stageStartedAt());
    }
}
