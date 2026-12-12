package com.orbit.server.domain.campaign.dto.command;

import com.orbit.server.domain.campaign.domain.TargetVehicle;
import com.orbit.server.domain.shared.VehicleAttributes;
import java.util.Objects;

/**
 * 캠페인 대상 조회에 쓰는 차량 조건. 다른 컨텍스트(체크인, 매니페스트 발급)가 캠페인 domain 의 {@link TargetVehicle} 을 직접 만들지 않도록
 * 서비스 경계에서 받는다.
 *
 * @param externalId 차량이 보낸 식별자. 카나리 단계 포함 여부를 정하는 해시에 쓴다. null 불가
 * @param model 차종. null 불가
 * @param hwVersion HW 버전. null 불가
 * @param region 지역. null 불가
 * @param factory 생산 공장. null 불가
 * @param currentVersion 현재 소프트웨어 버전. null 불가
 */
public record TargetVehicleCommand(
        String externalId, String model, String hwVersion, String region, String factory, String currentVersion) {

    public TargetVehicleCommand {
        Objects.requireNonNull(externalId, "externalId");
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(hwVersion, "hwVersion");
        Objects.requireNonNull(region, "region");
        Objects.requireNonNull(factory, "factory");
        Objects.requireNonNull(currentVersion, "currentVersion");
    }

    /**
     * 캠페인 domain 이 대상 조건과 비교할 차량으로 바꾼다.
     *
     * @return 이 조건의 스펙과 현재 버전을 담은 차량
     */
    // 카나리 단계 판정은 차량 스펙과 바뀌는 이유가 달라 externalId 는 TargetVehicle 에 넣지 않는다
    public TargetVehicle toTargetVehicle() {
        return new TargetVehicle(new VehicleAttributes(model, hwVersion, region, factory), currentVersion);
    }
}
