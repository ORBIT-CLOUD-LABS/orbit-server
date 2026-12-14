package com.orbit.server.domain.monitoring.dto.projection;

import com.orbit.server.domain.shared.VehicleAttributes;
import java.util.Objects;

/**
 * 한 캠페인에 업데이트 결과를 아직 보고하지 않은 차량. 캠페인 대상 조건으로 진행 중인지 판정하는 데 쓴다.
 *
 * @param externalId 차량이 보내는 식별자. null 불가
 * @param model 차종. null 불가
 * @param hwVersion HW 버전. null 불가
 * @param region 지역. null 불가
 * @param factory 생산 공장. null 불가
 * @param currentVersion 마지막 체크인 때 기록한 현재 소프트웨어 버전. null 불가
 */
// 네이티브 쿼리 결과는 중첩 record 로 매핑되지 않아 컬럼을 평평하게 받고 attributes() 로 묶는다.
// 차량 속성의 null 검사는 VehicleAttributes 가 맡는다
public record UnreportedVehicle(
        String externalId, String model, String hwVersion, String region, String factory, String currentVersion) {

    public UnreportedVehicle {
        Objects.requireNonNull(externalId, "externalId");
        Objects.requireNonNull(currentVersion, "currentVersion");
    }

    /**
     * 캠페인 대상 판정에 넘길 차량 속성으로 묶는다.
     *
     * @return 이 차량의 차종·HW 버전·지역·생산 공장
     */
    public VehicleAttributes attributes() {
        return new VehicleAttributes(model, hwVersion, region, factory);
    }
}
