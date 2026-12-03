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

    // 선택지 조회 API 가 화면 검증에 쓰도록 공개한다
    public static final int MIN_SUCCESS_RATE = 1;
    public static final int MAX_SUCCESS_RATE = 100;
    public static final int MIN_REPORT_COUNT = 1;
    public static final int MIN_WAIT_MINUTES = 0;

    /**
     * @throws InvalidValueException 값이 허용 범위 밖인 경우
     */
    public AutoPromotionCondition {
        if (minSuccessRate < MIN_SUCCESS_RATE || minSuccessRate > MAX_SUCCESS_RATE) {
            throw new InvalidValueException(
                    "자동 승격 최소 성공률은 " + MIN_SUCCESS_RATE + "~" + MAX_SUCCESS_RATE + " 사이여야 합니다.");
        }
        if (minReportCount < MIN_REPORT_COUNT) {
            throw new InvalidValueException("자동 승격 최소 결과 보고 수는 " + MIN_REPORT_COUNT + " 이상이어야 합니다.");
        }
        if (minWaitMinutes < MIN_WAIT_MINUTES) {
            throw new InvalidValueException("자동 승격 최소 대기 시간은 " + MIN_WAIT_MINUTES + " 이상이어야 합니다.");
        }
    }
}
