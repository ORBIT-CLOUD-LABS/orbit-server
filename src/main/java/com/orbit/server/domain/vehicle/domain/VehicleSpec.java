package com.orbit.server.domain.vehicle.domain;

import com.orbit.server.global.error.InvalidValueException;
import com.orbit.server.global.error.Preconditions;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * 캠페인 대상 판정에 쓰는 차량의 차종·HW 버전·지역·생산 공장(차량 스펙). 다른 클래스의 주석은 이 넷을 나열하지 않고 "차량 스펙"이라 부른다.
 *
 * @param model 차종. 공백 불가, 50자 이하
 * @param hwVersion HW 버전. 공백 불가, 50자 이하
 * @param region 지역. 공백 불가, 50자 이하
 * @param factory 생산 공장. 공백 불가, 50자 이하. 공장을 받기 전에 등록한 차량은 재등록 전까지 UNKNOWN 이다
 */
@Embeddable
public record VehicleSpec(
        @Column(name = "model") String model,
        @Column(name = "hw_version") String hwVersion,
        @Column(name = "region") String region,
        @Column(name = "factory") String factory) {

    private static final int MAX_LENGTH = 50;

    /**
     * @throws InvalidValueException 값이 비어 있거나 50자를 넘는 경우
     */
    public VehicleSpec {
        Preconditions.requireText(model, MAX_LENGTH, "차종");
        Preconditions.requireText(hwVersion, MAX_LENGTH, "HW 버전");
        Preconditions.requireText(region, MAX_LENGTH, "지역");
        Preconditions.requireText(factory, MAX_LENGTH, "생산 공장");
    }
}
