package com.orbit.server.domain.campaign.dto.request;

import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotion;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotionMode;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStages;
import com.orbit.server.domain.campaign.dto.command.ChangeRolloutPolicyCommand;
import com.orbit.server.global.error.InvalidValueException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * 진행 중 카나리 정책 변경 요청. 등록 요청의 {@code rollout} 에서 바꿀 수 없는 선정 방식·우선 값을 뺀 모양이다. 일부만 보내는 것이 아니라
 * 바뀐 뒤 값 전체를 보낸다. 값 범위와 조합 규칙은 도메인 값 객체가 검증한다.
 *
 * @param stages 단계별 누적 비율(%). 단계 수와 이미 시작한 단계의 비율은 지금과 같아야 한다
 * @param promotion 승격 방식
 * @param autoPromotion 자동 승격 조건. {@code AUTO} 면 필수, {@code MANUAL} 이면 생략
 * @param autoHalt 자동 중단 기준. 생략하면 자동 중단을 쓰지 않는다
 */
// 생략과 null 을 구분하지 않는 record 로는 "그대로 둠"과 "끔"을 나눌 수 없어 merge-patch 대신 전체 값을 받는다
public record ChangeRolloutPolicyRequest(
        @NotNull List<Integer> stages,
        @NotNull RolloutPromotionMode promotion,
        @Valid RegisterCampaignRequest.AutoPromotion autoPromotion,
        @Valid RegisterCampaignRequest.AutoHalt autoHalt) {

    /**
     * @return 정책 변경 커맨드
     * @throws InvalidValueException 단계 비율 규칙을 어기거나 승격 방식과 자동 승격 조건이 맞지 않는 경우
     */
    public ChangeRolloutPolicyCommand toCommand() {
        return new ChangeRolloutPolicyCommand(
                new RolloutStages(stages),
                new RolloutPromotion(promotion, autoPromotion == null ? null : autoPromotion.toCondition()),
                autoHalt == null ? null : autoHalt.toCondition());
    }
}
