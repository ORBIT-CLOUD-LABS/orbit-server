package com.orbit.server.domain.update.service.result;

import java.math.BigDecimal;

/**
 * 매니페스트 발급에 필요한 차량 상태 한 행. {@code VehicleStateRepository#findManifestStateById} 의 조회 결과다.
 *
 * <p>위치를 받은 적 없으면 위도·경도·위치 경과 시간이 모두 null 이다.
 *
 * @param currentVersion 마지막 체크인 때 기록한 현재 버전
 * @param latitude 마지막 위치의 위도. 위치가 없으면 null
 * @param longitude 마지막 위치의 경도. 위치가 없으면 null
 * @param locationAgeMicros DB 시계로 잰, 위치를 받은 뒤 지난 시간(마이크로초). 위치가 없으면 null
 */
public record ManifestStateRow(
        String currentVersion, BigDecimal latitude, BigDecimal longitude, Long locationAgeMicros) {}
