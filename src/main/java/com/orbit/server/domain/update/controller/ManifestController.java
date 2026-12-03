package com.orbit.server.domain.update.controller;

import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.edge.exception.EdgeErrorCode;
import com.orbit.server.domain.update.dto.response.ManifestResponse;
import com.orbit.server.domain.update.service.ManifestService;
import com.orbit.server.domain.vehicle.exception.VehicleErrorCode;
import com.orbit.server.global.openapi.ApiErrorCodes;
import com.orbit.server.global.openapi.ApiTags;
import com.orbit.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 체크인에서 업데이트 대상으로 판정받은 차량이 호출하는 매니페스트 API. */
@Tag(name = ApiTags.VEHICLE_UPDATE)
@RestController
@RequestMapping("/api/v1/vehicles")
@RequiredArgsConstructor
public class ManifestController {

    private final ManifestService manifestService;

    /**
     * 요청 시점에 대상 여부를 다시 확인하고 파일 정보와 가까운 Edge 의 다운로드 URL 을 응답한다.
     *
     * <p>차량 토큰과 경로 {@code vehicleId} 확인은 이 경로에 건 보안 필터가 먼저 한다.
     *
     * @param vehicleId 차량 식별자
     * @param campaignId 체크인에서 받은 캠페인 ID
     * @return 캠페인 ID, 목표 버전, 파일 크기·해시, 고른 Edge, 다운로드 URL 과 예비 URL
     */
    @GetMapping("/{vehicleId}/campaigns/{campaignId}/manifest")
    @ApiErrorCodes(
            type = VehicleErrorCode.class,
            codes = {"VEHICLE_MISMATCH"})
    @ApiErrorCodes(
            type = CampaignErrorCode.class,
            codes = {"CAMPAIGN_NOT_FOUND", "NOT_UPDATE_TARGET", "CAMPAIGN_PAUSED", "CAMPAIGN_INACTIVE"})
    @ApiErrorCodes(
            type = EdgeErrorCode.class,
            codes = {"NO_AVAILABLE_EDGE"})
    public ApiResponse<ManifestResponse> getManifest(@PathVariable String vehicleId, @PathVariable Long campaignId) {
        return ApiResponse.success(ManifestResponse.from(manifestService.issue(vehicleId, campaignId)));
    }
}
