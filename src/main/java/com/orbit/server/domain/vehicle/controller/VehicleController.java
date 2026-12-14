package com.orbit.server.domain.vehicle.controller;

import com.orbit.server.domain.vehicle.dto.request.RegisterVehicleRequest;
import com.orbit.server.domain.vehicle.dto.response.VehicleRegistrationResponse;
import com.orbit.server.domain.vehicle.dto.result.VehicleRegistrationResult;
import com.orbit.server.domain.vehicle.service.VehicleRegistrationService;
import com.orbit.server.global.error.CommonErrorCode;
import com.orbit.server.global.openapi.ApiErrorCodes;
import com.orbit.server.global.openapi.ApiTags;
import com.orbit.server.global.response.ApiResponse;
import com.orbit.server.global.response.SuccessCode;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 차량이 호출하는 API. */
@Tag(name = ApiTags.VEHICLE_REGISTRATION)
@RestController
@RequestMapping("/api/v1/vehicles")
@RequiredArgsConstructor
public class VehicleController {

    private final VehicleRegistrationService vehicleRegistrationService;

    /**
     * 차량을 등록하고 차량별 토큰을 발급한다. 재등록하면 기존 토큰은 폐기된다. (VEHICLE-REQ-002 / VEHICLE-POL-003)
     *
     * <p>공통 등록 키 확인은 이 경로에 건 보안 필터가 먼저 한다.
     *
     * @param request 차량 식별자, 차종, HW 버전, 지역, 현재 버전
     * @return 처음 등록이면 201, 재등록이면 200 과 새 토큰
     */
    @PostMapping("/register")
    // 공통 응답 타입 ApiResponse 와 이름이 같아 Swagger 어노테이션은 전체 이름으로 쓴다
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "201",
            description = "처음 등록",
            useReturnTypeSchema = true)
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "200",
            description = "재등록. 기존 토큰은 폐기된다",
            useReturnTypeSchema = true)
    // 같은 차량의 최초 등록이 동시에 왔거나, 다시 시도해도 동시 등록과 데드락이 난 경우. 차량은 같은 요청을 다시 보내면 된다 (#261)
    @ApiErrorCodes(
            type = CommonErrorCode.class,
            codes = {"CONFLICT"})
    public ResponseEntity<ApiResponse<VehicleRegistrationResponse>> register(
            @Valid @RequestBody RegisterVehicleRequest request) {
        VehicleRegistrationResult result = vehicleRegistrationService.register(request.toCommand());
        SuccessCode successCode = result.created() ? SuccessCode.CREATED : SuccessCode.OK;
        return ResponseEntity.status(successCode.getStatus())
                .body(ApiResponse.success(successCode, VehicleRegistrationResponse.from(result)));
    }
}
