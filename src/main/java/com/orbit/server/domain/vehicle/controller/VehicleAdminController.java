package com.orbit.server.domain.vehicle.controller;

import com.orbit.server.domain.vehicle.exception.VehicleErrorCode;
import com.orbit.server.domain.vehicle.service.VehicleDeletionService;
import com.orbit.server.global.openapi.ApiErrorCodes;
import com.orbit.server.global.openapi.ApiTags;
import com.orbit.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 관리자용 차량 API. */
@Tag(name = ApiTags.ADMIN_VEHICLE)
@RestController
@RequestMapping("/api/v1/admin/vehicles")
@RequiredArgsConstructor
public class VehicleAdminController {

    private final VehicleDeletionService vehicleDeletionService;

    /**
     * 차량과 그 차량의 토큰·현재 상태·업데이트 결과·업데이트 이벤트를 삭제한다. 부하테스트로 등록한 차량을 정리하는 데 쓴다. 되돌릴 수 없고,
     * 그 차량이 속했던 캠페인의 집계도 바뀐다. (#213)
     *
     * @param vehicleId 차량이 보내는 식별자. 비어 있거나 64자를 넘으면 400 INVALID_INPUT
     * @return 200. 응답 본문의 {@code data} 는 null
     */
    @DeleteMapping("/{vehicleId}")
    @ApiErrorCodes(
            type = VehicleErrorCode.class,
            codes = {"VEHICLE_NOT_FOUND"})
    public ApiResponse<Void> delete(@PathVariable String vehicleId) {
        vehicleDeletionService.delete(vehicleId);
        return ApiResponse.success(null);
    }
}
