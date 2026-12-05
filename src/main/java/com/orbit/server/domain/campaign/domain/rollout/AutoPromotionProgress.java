package com.orbit.server.domain.campaign.domain.rollout;

import java.time.Duration;
import java.util.Objects;

/**
 * 자동 승격 조건을 지금 얼마나 충족했는지. 진행 현황이 보여 주고, 자동 승격(#193)이 {@link #satisfied()} 로 판정한다. (#192)
 *
 * @param condition 자동 승격 조건. null 불가
 * @param results 현재 단계에 새로 포함된 차량의 결과 수. null 불가
 * @param elapsed 현재 단계 시작 뒤 지난 시간. 0 이상. null 불가
 */
public record AutoPromotionProgress(AutoPromotionCondition condition, StageResults results, Duration elapsed) {

    public AutoPromotionProgress {
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(results, "results");
        Objects.requireNonNull(elapsed, "elapsed");
        if (elapsed.isNegative()) {
            throw new IllegalArgumentException("지난 시간은 0 이상이어야 합니다: " + elapsed);
        }
    }

    /**
     * @return 성공률이 최소 성공률 이상이면 true. 보고가 없으면 false
     */
    public boolean successRateMet() {
        return results.successRateAtLeast(condition.minSuccessRate());
    }

    /**
     * @return 결과 보고 수가 최소 결과 보고 수 이상이면 true
     */
    public boolean reportCountMet() {
        return results.reportCount() >= condition.minReportCount();
    }

    /**
     * @return 단계 시작 뒤 최소 대기 시간이 지났으면 true
     */
    public boolean waitMet() {
        return elapsed.compareTo(Duration.ofMinutes(condition.minWaitMinutes())) >= 0;
    }

    /**
     * @return 세 조건을 모두 충족하면 true. 이때 자동 승격한다 (#161)
     */
    public boolean satisfied() {
        return successRateMet() && reportCountMet() && waitMet();
    }
}
