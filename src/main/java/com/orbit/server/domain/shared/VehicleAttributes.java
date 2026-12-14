package com.orbit.server.domain.shared;

import java.util.Objects;

/**
 * 캠페인 대상 판정에 쓰는 차량 속성. 차량 등록 때 받은 차종·HW 버전·지역·생산 공장이다. (VEHICLE-POL-001)
 *
 * <p>차량·진행 현황 컨텍스트가 읽은 값을 캠페인 컨텍스트가 그대로 대상 조건과 비교하므로, 세 컨텍스트가 같은 묶음을 쓰도록 Shared Kernel 에
 * 둔다. 속성이 늘면 이 타입과 이 값을 만드는 조회, 대상 조건만 고친다.
 *
 * <p>값은 대소문자·악센트·끝 공백까지 그대로 비교한다. 길이 같은 입력 규칙은 등록하는 쪽(차량의 {@code VehicleSpec})이 맡는다.
 *
 * @param model 차종. null 불가
 * @param hwVersion HW 버전. null 불가
 * @param region 지역. null 불가
 * @param factory 생산 공장. null 불가
 */
public record VehicleAttributes(String model, String hwVersion, String region, String factory) {

    public VehicleAttributes {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(hwVersion, "hwVersion");
        Objects.requireNonNull(region, "region");
        Objects.requireNonNull(factory, "factory");
    }
}
