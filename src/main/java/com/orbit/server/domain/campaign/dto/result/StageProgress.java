package com.orbit.server.domain.campaign.dto.result;

/**
 * 카나리 한 단계에 새로 포함된 차량의 진행 현황. 대상 차량은 성공·실패·진행 중 차량을 더한다. (#192)
 *
 * @param stage 단계. 1 부터 센다
 * @param cumulativePercent 이 단계까지의 누적 비율(%)
 * @param succeeded 업데이트에 성공한 차량 수
 * @param failed 업데이트에 실패한 차량 수
 * @param inProgress 결과를 보고하지 않았고 대상 조건에 맞으며 아직 목표 버전이 아닌 차량 수
 */
public record StageProgress(int stage, int cumulativePercent, long succeeded, long failed, long inProgress) {

    /**
     * @return 이 단계에 새로 포함된 대상 차량 수
     */
    public long targetVehicles() {
        return succeeded + failed + inProgress;
    }
}
