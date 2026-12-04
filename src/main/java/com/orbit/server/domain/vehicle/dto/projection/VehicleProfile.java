package com.orbit.server.domain.vehicle.dto.projection;

/**
 * 체크인에서 쓰는 차량 정보. 상태를 기록할 차량 ID 와 캠페인 대상 판정에 쓸 차종·HW 버전·지역·생산 공장을 담는다. (VEHICLE-REQ-001)
 *
 * <p>다른 컨텍스트에 엔티티 대신 필요한 차량 정보만 전달하도록 DB 에서 바로 이 형태로 읽는다.
 *
 * @param vehicleId 차량 ID
 * @param externalId 등록 때 저장한 차량 식별자. 요청 경로의 식별자는 대소문자가 달라도 같은 차량으로 찾으므로, 식별자로 값을 계산할
 *     때(카나리 단계 판정)는 요청 값 대신 이 값을 쓴다
 * @param model 차종
 * @param hwVersion HW 버전
 * @param region 지역
 * @param factory 생산 공장
 */
public record VehicleProfile(
        Long vehicleId, String externalId, String model, String hwVersion, String region, String factory) {}
