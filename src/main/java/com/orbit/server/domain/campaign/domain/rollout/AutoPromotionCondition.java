package com.orbit.server.domain.campaign.domain.rollout;

import com.orbit.server.global.error.InvalidValueException;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * 카나리 자동 승격 조건. 현재 단계에 새로 포함된 차량의 결과로 셋을 모두 만족해야 다음 단계로 넘어간다. (#161)
 *
 * @param minSuccessRate 최소 성공률(%). 1~100
 * @param minReportCount 최소 결과 보고 수. 1 이상
 * @param minWaitMinutes 단계 시작 뒤 최소 대기 시간(분). 0 이상
 */
@Embeddable
public record AutoPromotionCondition(
        @Column(name = "rollout_auto_min_success_rate") int minSuccessRate,
        @Column(name = "rollout_auto_min_report_count") int minReportCount,
        @Column(name = "rollout_auto_min_wait_minutes") int minWaitMinutes) {

    private static final int MIN_RATE = 1;
    private static final int MAX_RATE = 100;

    /**
     * @throws InvalidValueException 값이 허용 범위 밖인 경우
     */
    public AutoPromotionCondition {
        if (minSuccessRate < MIN_RATE || minSuccessRate > MAX_RATE) {
            throw new InvalidValueException("자동 승격 최소 성공률은 " + MIN_RATE + "~" + MAX_RATE + " 사이여야 합니다.");
        }
        if (minReportCount < 1) {
            throw new InvalidValueException("자동 승격 최소 결과 보고 수는 1 이상이어야 합니다.");
        }
        if (minWaitMinutes < 0) {
            throw new InvalidValueException("자동 승격 최소 대기 시간은 0 이상이어야 합니다.");
        }
    }
}
