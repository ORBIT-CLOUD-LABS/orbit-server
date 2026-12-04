package com.orbit.server.domain.campaign.domain.rollout.selection;

/**
 * 카나리 단계가 시작될 때 센 대상 차량 수. 우선 선정 방식의 단계 경계({@link StageCutoffs#prioritized})를 계산하는 데 쓴다. (#190)
 *
 * <p>체크인마다 세지 않도록 단계 시작 때 한 번 세어 넘긴다.
 *
 * @param totalCount 캠페인 대상 조건(차종·HW 버전·지역·생산 공장)에 맞는 차량 수. 0 이상
 * @param priorityCount 그중 우선할 지역·공장의 차량 수. 0 이상 totalCount 이하
 */
public record StageAudience(long totalCount, long priorityCount) {

    public StageAudience {
        if (totalCount < 0) {
            throw new IllegalArgumentException("대상 차량 수는 0 이상이어야 합니다: " + totalCount);
        }
        if (priorityCount < 0 || priorityCount > totalCount) {
            throw new IllegalArgumentException(
                    "우선 그룹 차량 수는 0 이상 대상 차량 수 이하여야 합니다: " + priorityCount + "/" + totalCount);
        }
    }
}
