package com.orbit.server.domain.campaign.dto.result;

import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotionMode;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelectionMethod;
import java.time.Instant;
import java.util.List;

/**
 * 캠페인 상세의 카나리 정책과 진행 상태.
 *
 * @param selection 선정 방식
 * @param priorityValues 우선할 지역·공장. 이름 순서. 비율 방식이면 비어 있다
 * @param stages 단계별 누적 비율(%)
 * @param promotion 승격 방식
 * @param autoPromotion 자동 승격 조건. 수동 승격이면 null
 * @param autoHalt 자동 중단 기준. 자동 중단을 쓰지 않으면 null
 * @param currentStage 현재 단계. 1 부터 센다
 * @param stageStartedAt 현재 단계 시작 시각
 */
public record CampaignRolloutDetail(
        RolloutSelectionMethod selection,
        List<String> priorityValues,
        List<Integer> stages,
        RolloutPromotionMode promotion,
        AutoPromotionCondition autoPromotion,
        AutoHaltCondition autoHalt,
        int currentStage,
        Instant stageStartedAt) {

    public CampaignRolloutDetail {
        priorityValues = List.copyOf(priorityValues);
        stages = List.copyOf(stages);
    }

    /**
     * 우선 값과 단계를 지연 로딩하므로 트랜잭션 안에서 부른다.
     *
     * @param rollout 캠페인의 카나리 정책과 진행 상태
     * @return 카나리 정책 상세. 우선 값은 응답 순서가 요청마다 바뀌지 않도록 이름 순서로 담는다
     */
    static CampaignRolloutDetail of(CampaignRollout rollout) {
        RolloutPolicy policy = rollout.getPolicy();
        return new CampaignRolloutDetail(
                policy.getSelection().getMethod(),
                policy.getSelection().getPriorityValues().stream().sorted().toList(),
                policy.getStages().getCumulativePercents(),
                policy.getPromotion().getMode(),
                policy.getPromotion().getAutoCondition().orElse(null),
                policy.getAutoHalt().orElse(null),
                rollout.getCurrentStage(),
                rollout.getStageStartedAt());
    }
}
