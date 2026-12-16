package com.orbit.server.domain.campaign.dto.response;

/**
 * 캠페인을 등록하기 전에 조회한 대상 차량 수. (#277)
 *
 * @param vehicleCount 대상 조건에 맞는 등록 차량 수. 차량이 켜져 있는지와 현재 버전은 보지 않는다. 차량이 없으면 0
 */
public record TargetVehicleCountResponse(long vehicleCount) {}
