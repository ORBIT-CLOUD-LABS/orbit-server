package com.orbit.server.domain.monitoring.dto.projection;

import com.orbit.server.domain.campaign.dto.command.ReportedVehicleCommand;
import java.util.Objects;

/**
 * 한 캠페인에 업데이트 결과를 보고한 차량. 카나리 단계별 집계에서 차량이 처음 포함된 단계를 가리는 데 쓴다. (#192)
 *
 * <p>update 컨텍스트의 enum 을 참조하지 않도록 결과는 문자열로 둔다.
 *
 * @param externalId 저장된 차량 식별자. 체크인 판정과 같은 버킷이 나오도록 DB 값을 그대로 쓴다. null 불가
 * @param region 지역. null 불가
 * @param factory 생산 공장. null 불가
 * @param result 업데이트 결과(SUCCEEDED, FAILED). null 불가
 */
public record ReportedVehicle(String externalId, String region, String factory, String result) {

    private static final String SUCCEEDED = "SUCCEEDED";

    public ReportedVehicle {
        Objects.requireNonNull(externalId, "externalId");
        Objects.requireNonNull(region, "region");
        Objects.requireNonNull(factory, "factory");
        Objects.requireNonNull(result, "result");
    }

    /**
     * @return 성공을 보고했으면 true
     */
    public boolean succeeded() {
        return SUCCEEDED.equals(result);
    }

    /**
     * @return 캠페인 컨텍스트에 넘길 입력. 진행 현황과 자동 판정(#193)이 같은 값을 넘긴다
     */
    public ReportedVehicleCommand toCommand() {
        return new ReportedVehicleCommand(externalId, region, factory, succeeded());
    }
}
