package com.orbit.server.domain.vehicle.dto.projection;

import com.orbit.server.domain.shared.VehicleAttributes;

/**
 * 차종·HW 버전·지역·생산 공장이 모두 같은 차량 수. 값은 대소문자·악센트·끝 공백까지 같아야 같은 묶음이다.
 *
 * @param model 차종
 * @param hwVersion HW 버전
 * @param region 지역
 * @param factory 생산 공장
 * @param count 차량 수
 */
// 네이티브 쿼리 결과는 중첩 record 로 매핑되지 않아 컬럼을 평평하게 받고 attributes() 로 묶는다
public record VehicleSpecCount(String model, String hwVersion, String region, String factory, long count) {

    /**
     * 캠페인 대상 판정에 넘길 차량 속성으로 묶는다.
     *
     * @return 이 묶음의 차종·HW 버전·지역·생산 공장
     */
    public VehicleAttributes attributes() {
        return new VehicleAttributes(model, hwVersion, region, factory);
    }
}
