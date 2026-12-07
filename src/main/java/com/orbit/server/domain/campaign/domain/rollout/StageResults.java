package com.orbit.server.domain.campaign.domain.rollout;

import java.util.OptionalDouble;

/**
 * 카나리 한 단계에 새로 포함된 차량이 보고한 업데이트 결과 수. 자동 승격·자동 중단 판정과 진행 현황이 같은 값을 쓴다. (#192)
 *
 * @param succeeded 성공을 보고한 차량 수. 0 이상
 * @param failed 실패를 보고한 차량 수. 0 이상
 */
public record StageResults(long succeeded, long failed) {

    public StageResults {
        if (succeeded < 0 || failed < 0) {
            throw new IllegalArgumentException("결과 수는 0 이상이어야 합니다: " + succeeded + "/" + failed);
        }
    }

    /**
     * @return 결과를 보고한 차량 수. 성공과 실패를 더한다
     */
    public long reportCount() {
        return succeeded + failed;
    }

    /**
     * @return 보고한 결과 중 성공 비율(%). 보고가 없으면 빈 값
     */
    public OptionalDouble successRate() {
        if (reportCount() == 0) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of((double) succeeded * RolloutStages.FULL_PERCENT / reportCount());
    }

    /**
     * 성공률이 기준 이상인지 판정한다. 나눗셈 오차로 경계값에서 판정이 흔들리지 않게 정수로 비교한다.
     *
     * @param percent 기준 성공률(%)
     * @return 보고가 있고 성공률이 기준 이상이면 true
     */
    public boolean successRateAtLeast(int percent) {
        return reportCount() > 0 && succeeded * RolloutStages.FULL_PERCENT >= (long) percent * reportCount();
    }

    /**
     * 실패율이 기준을 넘는지 판정한다. {@link #successRateAtLeast} 처럼 정수로 비교한다.
     *
     * @param percent 기준 실패율(%)
     * @return 보고가 있고 실패율이 기준보다 크면 true. 기준과 같으면 false
     */
    public boolean failureRateOver(int percent) {
        return reportCount() > 0 && failed * RolloutStages.FULL_PERCENT > (long) percent * reportCount();
    }
}
