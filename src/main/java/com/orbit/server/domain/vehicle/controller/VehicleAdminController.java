package com.orbit.server.domain.vehicle.controller;

import com.orbit.server.domain.vehicle.exception.VehicleErrorCode;
import com.orbit.server.domain.vehicle.service.VehicleDeletionService;
import com.orbit.server.global.openapi.ApiErrorCodes;
import com.orbit.server.global.openapi.ApiTags;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 관리자용 차량 API. */
@Tag(name = ApiTags.ADMIN_VEHICLE)
@RestController
@RequestMapping("/api/v1/admin/vehicles")
@RequiredArgsConstructor
public class VehicleAdminController {

    private final VehicleDeletionService vehicleDeletionService;

    /**
     * 차량을 삭제한다. 되돌릴 수 없다. 함께 지우는 데이터와 용도는 {@link VehicleDeletionService} 를 따른다. (#213)
     *
     * @param vehicleId 차량이 보내는 식별자. 비어 있거나 64자를 넘으면 400 INVALID_INPUT
     */
    // 돌려줄 값이 없어 docs/spring-java/api.md 의 DELETE 규칙대로 본문 없는 204 로 응답한다. 실패는 그대로 ApiResponse 다
    @DeleteMapping("/{vehicleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiErrorCodes(
            type = VehicleErrorCode.class,
            codes = {"VEHICLE_NOT_FOUND"})
    public void delete(@PathVariable String vehicleId) {
        vehicleDeletionService.delete(vehicleId);
    }
}
