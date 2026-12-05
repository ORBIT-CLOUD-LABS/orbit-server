package com.orbit.server.domain.campaign.dto.command;

import java.util.Objects;

/**
 * 캠페인에 업데이트 결과를 보고한 차량. 카나리 단계별 집계의 입력이다. (#192)
 *
 * @param externalId 저장된 차량 식별자. 체크인 판정과 같은 버킷이 나오도록 DB 값을 넘긴다. null 불가
 * @param region 차량의 지역. null 불가
 * @param factory 차량의 생산 공장. null 불가
 * @param succeeded 성공을 보고했으면 true, 실패면 false
 */
public record ReportedVehicleCommand(String externalId, String region, String factory, boolean succeeded) {

    public ReportedVehicleCommand {
        Objects.requireNonNull(externalId, "externalId");
        Objects.requireNonNull(region, "region");
        Objects.requireNonNull(factory, "factory");
    }
}
