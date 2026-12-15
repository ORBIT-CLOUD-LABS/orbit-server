package com.orbit.server.domain.update.domain;

/**
 * 차량이 마지막 체크인에서 알려 준 업데이트 진행 상태. 결과({@code lastUpdate})가 오기 전에도 대시보드가 업데이트 중인 차량을 구분하게
 * 한다.
 *
 * <p>진행 상태를 보내지 않은 구버전 차량과 모르는 값을 보낸 차량은 {@link #UNKNOWN} 이다. 이전 값을 그대로 두면 오래된 상태가 최신처럼
 * 보이기 때문이다.
 *
 * @param stage 진행 단계. 알 수 없으면 null
 * @param campaignId 받거나 설치하는 중인 캠페인 ID. 업데이트 중이 아니면 null
 */
public record VehicleProgress(UpdateProgress stage, Long campaignId) {

    /** 진행 상태를 알 수 없는 차량. */
    public static final VehicleProgress UNKNOWN = new VehicleProgress(null, null);

    /**
     * 업데이트 중이 아닌데 온 캠페인 ID 는 버린다. 대기 중인 차량에 캠페인이 남으면 그 캠페인을 받는 중으로 보이기 때문이다.
     */
    public VehicleProgress {
        if (stage == null || !stage.isUpdating()) {
            campaignId = null;
        }
    }
}
