package com.orbit.server.domain.campaign.dto.command;

import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotion;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStages;
import java.util.Objects;

/**
 * 진행 중 카나리 정책 변경 요청. 바꿀 수 있는 부분의 바뀐 뒤 값 전체를 담는다.
 *
 * @param stages 단계별 누적 비율
 * @param promotion 승격 방식
 * @param autoHalt 자동 중단 기준. null 이면 자동 중단을 쓰지 않는다
 */
public record ChangeRolloutPolicyCommand(RolloutStages stages, RolloutPromotion promotion, AutoHaltCondition autoHalt) {

    public ChangeRolloutPolicyCommand {
        Objects.requireNonNull(stages, "stages");
        Objects.requireNonNull(promotion, "promotion");
    }
}
