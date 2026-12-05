package com.orbit.server.domain.campaign.domain.rollout;

import com.orbit.server.global.error.InvalidValueException;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * 카나리 자동 중단 기준. 결과 보고가 최소 수 이상 모였고 실패율이 최대 실패율을 넘으면 캠페인을 일시 중지한다. 승격 방식과 관계없이
 * 적용한다. (#161)
 *
 * @param maxFailureRate 최대 실패율(%). 0~99. 넘으면 중단하므로 100 은 중단할 일이 없어 받지 않는다
 * @param minReportCount 판정에 필요한 최소 결과 보고 수. 1 이상
 */
@Embeddable
public record AutoHaltCondition(
        @Column(name = "rollout_halt_max_failure_rate") int maxFailureRate,
        @Column(name = "rollout_halt_min_report_count") int minReportCount) {

    // 선택지 조회 API 가 화면 검증에 쓰도록 공개한다
    public static final int MIN_FAILURE_RATE = 0;
    public static final int MAX_FAILURE_RATE = 99;
    public static final int MIN_REPORT_COUNT = 1;

    /**
     * @throws InvalidValueException 값이 허용 범위 밖인 경우
     */
    public AutoHaltCondition {
        if (maxFailureRate < MIN_FAILURE_RATE || maxFailureRate > MAX_FAILURE_RATE) {
            throw new InvalidValueException(
                    "자동 중단 최대 실패율은 " + MIN_FAILURE_RATE + "~" + MAX_FAILURE_RATE + " 사이여야 합니다.");
        }
        if (minReportCount < MIN_REPORT_COUNT) {
            throw new InvalidValueException("자동 중단 최소 결과 보고 수는 " + MIN_REPORT_COUNT + " 이상이어야 합니다.");
        }
    }

    /**
     * 결과가 자동 중단 기준을 넘었는지 판정한다. (#193)
     *
     * <p>보고 수는 자동 승격 조건과 같게 최소 수 "이상"으로 본다. 실패율은 최대 실패율과 같으면 넘지 않은 것이다.
     *
     * @param results 현재 단계에 새로 포함된 차량의 결과 수
     * @return 보고가 최소 수 이상 모였고 실패율이 최대 실패율보다 크면 true
     */
    public boolean exceededBy(StageResults results) {
        return results.reportCount() >= minReportCount && results.failureRateOver(maxFailureRate);
    }
}
