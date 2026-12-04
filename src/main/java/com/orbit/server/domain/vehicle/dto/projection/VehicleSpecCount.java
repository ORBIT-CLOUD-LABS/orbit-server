package com.orbit.server.domain.vehicle.dto.projection;

/**
 * 차종·HW 버전·지역·생산 공장이 모두 같은 차량 수. 값은 대소문자·악센트·끝 공백까지 같아야 같은 묶음이다.
 *
 * @param model 차종
 * @param hwVersion HW 버전
 * @param region 지역
 * @param factory 생산 공장
 * @param count 차량 수
 */
public record VehicleSpecCount(String model, String hwVersion, String region, String factory, long count) {}
