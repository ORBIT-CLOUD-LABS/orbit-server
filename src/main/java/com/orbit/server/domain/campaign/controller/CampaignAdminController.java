package com.orbit.server.domain.campaign.controller;

import com.orbit.server.domain.artifact.exception.ArtifactErrorCode;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.dto.condition.CampaignFilter;
import com.orbit.server.domain.campaign.dto.request.ChangeCampaignStatusRequest;
import com.orbit.server.domain.campaign.dto.request.ChangeRolloutPolicyRequest;
import com.orbit.server.domain.campaign.dto.request.PromoteRolloutRequest;
import com.orbit.server.domain.campaign.dto.request.RegisterCampaignRequest;
import com.orbit.server.domain.campaign.dto.response.CampaignDetailResponse;
import com.orbit.server.domain.campaign.dto.response.CampaignListResponse;
import com.orbit.server.domain.campaign.dto.response.CampaignRegistrationResponse;
import com.orbit.server.domain.campaign.dto.response.RolloutOptionsResponse;
import com.orbit.server.domain.campaign.dto.response.TargetVehicleCountResponse;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.service.CampaignDeletionService;
import com.orbit.server.domain.campaign.service.CampaignDetailService;
import com.orbit.server.domain.campaign.service.CampaignListService;
import com.orbit.server.domain.campaign.service.CampaignRegistrationService;
import com.orbit.server.domain.campaign.service.CampaignStatusChangeService;
import com.orbit.server.domain.campaign.service.RolloutAudienceCounter;
import com.orbit.server.domain.campaign.service.RolloutPolicyChangeService;
import com.orbit.server.domain.campaign.service.RolloutPromotionService;
import com.orbit.server.global.openapi.ApiErrorCodes;
import com.orbit.server.global.openapi.ApiTags;
import com.orbit.server.global.response.ApiResponse;
import com.orbit.server.global.response.SuccessCode;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.propertyeditors.CustomCollectionEditor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 관리자용 캠페인 API. */
@Tag(name = ApiTags.ADMIN_CAMPAIGN)
@RestController
@RequestMapping("/api/v1/admin/campaigns")
@RequiredArgsConstructor
public class CampaignAdminController {

    private final CampaignRegistrationService campaignRegistrationService;
    private final CampaignListService campaignListService;
    private final CampaignDetailService campaignDetailService;
    private final CampaignStatusChangeService campaignStatusChangeService;
    private final RolloutPromotionService rolloutPromotionService;
    private final RolloutPolicyChangeService rolloutPolicyChangeService;
    private final CampaignDeletionService campaignDeletionService;
    private final RolloutAudienceCounter rolloutAudienceCounter;

    // Spring 은 한 번 보낸 query 값을 Set 으로 바꿀 때 쉼표로 나누고 공백을 잘라 낸다. 등록 요청(JSON)은 값을 그대로 받으므로,
    // 대상 차량 수 조회가 같은 조건으로 등록했을 때와 다른 수를 내지 않도록 보낸 값 하나를 원소 하나로 그대로 담는다 (#277)
    @InitBinder({"hwVersions", "regions", "factories"})
    void bindTargetConditionsAsSent(WebDataBinder binder) {
        binder.registerCustomEditor(Set.class, new CustomCollectionEditor(Set.class));
    }

    /**
     * 대상 조건·목표 버전·기간으로 캠페인을 등록한다. 등록 즉시 활성 상태가 된다. (CAMPAIGN-REQ-001 / CAMPAIGN-POL-001)
     *
     * @param request 이름, 파일 ID, 목표 버전, 대상 조건, 적용 기간
     * @return 201 과 등록한 캠페인 ID
     */
    @PostMapping
    // 공통 응답 타입 ApiResponse 와 이름이 같아 Swagger 어노테이션은 전체 이름으로 쓴다
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "201",
            description = "등록 성공",
            useReturnTypeSchema = true)
    @ApiErrorCodes(
            type = CampaignErrorCode.class,
            codes = {"ACTIVE_CAMPAIGN_EXISTS"})
    @ApiErrorCodes(
            type = ArtifactErrorCode.class,
            codes = {"ARTIFACT_NOT_FOUND", "ARTIFACT_REVOKED"})
    public ResponseEntity<ApiResponse<CampaignRegistrationResponse>> register(
            @Valid @RequestBody RegisterCampaignRequest request) {
        Long campaignId = campaignRegistrationService.register(request.toCommand());
        return ResponseEntity.status(SuccessCode.CREATED.getStatus())
                .body(ApiResponse.success(SuccessCode.CREATED, new CampaignRegistrationResponse(campaignId)));
    }

    /**
     * 등록한 캠페인 목록을 상태·차종으로 필터링해 조회한다. 목표 버전은 캠페인이 배포하는 Artifact 의 버전이다.
     *
     * @param status 캠페인 상태. 선택이며, 없으면 모든 상태. 정의되지 않은 값이면 400 INVALID_INPUT
     * @param model 대상 차종. 선택이며, 없으면 모든 차종
     * @return 200 과 최근 등록한 순서의 캠페인 목록
     */
    @GetMapping
    public ApiResponse<CampaignListResponse> findAll(
            @RequestParam(required = false) CampaignStatus status, @RequestParam(required = false) String model) {
        return ApiResponse.success(
                CampaignListResponse.from(campaignListService.findAll(new CampaignFilter(status, model))));
    }

    /**
     * 캠페인 등록 화면이 고를 수 있는 카나리 정책 선택지와 값 범위·기본값을 조회한다. (#161)
     *
     * @return 200 과 카나리 정책 선택지
     */
    // DB 를 읽지 않고 도메인 규칙을 그대로 내려주므로 서비스를 거치지 않는다
    @GetMapping("/rollout-options")
    public ApiResponse<RolloutOptionsResponse> findRolloutOptions() {
        return ApiResponse.success(RolloutOptionsResponse.current());
    }

    /**
     * 캠페인을 등록하기 전에 대상 조건에 맞는 차량 수를 조회한다. 같은 조건으로 캠페인을 등록했을 때 카나리 단계 대상 수와 같은 규칙(값을
     * 정확히 비교)으로 세고, 차량이 켜져 있는지와 현재 버전은 보지 않는다. (#277)
     *
     * @param model 대상 차종. 필수. 비어 있거나 50자를 넘으면 400 INVALID_INPUT
     * @param hwVersions 대상 HW 버전. 선택이며, 없으면 전체. 여러 값은 파라미터를 반복해 보낸다. 쉼표는 값의 일부로 본다
     * @param regions 대상 지역. 선택이며, 없으면 전체
     * @param factories 대상 생산 공장. 선택이며, 없으면 전체
     * @return 200 과 대상 차량 수. 차량이 없는 차종이면 0
     */
    @GetMapping("/target-vehicle-count")
    public ApiResponse<TargetVehicleCountResponse> countTargetVehicles(
            @RequestParam String model,
            @RequestParam(required = false) Set<String> hwVersions,
            @RequestParam(required = false) Set<String> regions,
            @RequestParam(required = false) Set<String> factories) {
        long vehicleCount =
                rolloutAudienceCounter.countTargets(new CampaignTarget(model, hwVersions, regions, factories));
        return ApiResponse.success(new TargetVehicleCountResponse(vehicleCount));
    }

    /**
     * 캠페인 한 건의 대상 조건·기간·상태와 배포하는 Artifact 를 조회한다. 비활성 캠페인도 조회한다.
     *
     * @param campaignId 캠페인 ID
     * @return 200 과 캠페인 상세
     */
    @GetMapping("/{campaignId}")
    @ApiErrorCodes(
            type = CampaignErrorCode.class,
            codes = {"CAMPAIGN_NOT_FOUND"})
    public ApiResponse<CampaignDetailResponse> findById(@PathVariable Long campaignId) {
        return ApiResponse.success(CampaignDetailResponse.from(campaignDetailService.getById(campaignId)));
    }

    /**
     * 캠페인을 일시 중지·재개·비활성화한다. 일시 중지·비활성 캠페인은 이후 체크인 대상 판정과 매니페스트 발급에서 빠지고, 재개하면
     * 멈췄던 지점에서 이어 간다. 지금과 같은 상태로 바꾸면 그대로 두고 200 으로 응답한다.
     *
     * @param campaignId 캠페인 ID
     * @param request 바꿀 상태. 없거나 정의되지 않은 값이면 400 INVALID_INPUT
     * @return 200 과 상태를 바꾼 캠페인 상세
     */
    @PatchMapping("/{campaignId}")
    @ApiErrorCodes(
            type = CampaignErrorCode.class,
            codes = {"CAMPAIGN_NOT_FOUND", "CAMPAIGN_STATUS_NOT_CHANGEABLE"})
    public ApiResponse<CampaignDetailResponse> changeStatus(
            @PathVariable Long campaignId, @Valid @RequestBody ChangeCampaignStatusRequest request) {
        return ApiResponse.success(
                CampaignDetailResponse.from(campaignStatusChangeService.changeStatus(campaignId, request.status())));
    }

    /**
     * 카나리 캠페인을 다음 단계로 승격한다. 승격 방식이 자동이어도 수동으로 승격할 수 있다. (#161)
     *
     * @param campaignId 캠페인 ID
     * @param request 관리자가 보고 승격하려는 현재 단계. 없거나 1 보다 작거나 단계 수보다 크면 400 INVALID_INPUT
     * @return 200 과 승격한 캠페인 상세
     */
    @PostMapping("/{campaignId}/rollout/promote")
    @ApiErrorCodes(
            type = CampaignErrorCode.class,
            codes = {
                "CAMPAIGN_NOT_FOUND",
                "ROLLOUT_NOT_CONFIGURED",
                "CAMPAIGN_NOT_PROMOTABLE",
                "ROLLOUT_STAGE_CHANGED",
                "ROLLOUT_LAST_STAGE"
            })
    public ApiResponse<CampaignDetailResponse> promote(
            @PathVariable Long campaignId, @Valid @RequestBody PromoteRolloutRequest request) {
        return ApiResponse.success(
                CampaignDetailResponse.from(rolloutPromotionService.promote(campaignId, request.fromStage())));
    }

    /**
     * 진행 중인 카나리 캠페인의 아직 시작하지 않은 단계 비율과 승격 방식·자동 중단 기준을 바꾼다. 선정 방식·단계 수·이미 시작한 단계의
     * 비율은 바꿀 수 없고, 이미 포함된 차량은 그대로 포함된다. 일시 중지한 캠페인도 바꿀 수 있다. (#161)
     *
     * @param campaignId 캠페인 ID
     * @param request 바뀐 뒤 단계 비율·승격 방식·자동 승격 조건·자동 중단 기준 전체. 규칙을 어기면 400 INVALID_INPUT
     * @return 200 과 정책을 바꾼 캠페인 상세
     */
    @PatchMapping("/{campaignId}/rollout")
    @ApiErrorCodes(
            type = CampaignErrorCode.class,
            codes = {"CAMPAIGN_NOT_FOUND", "ROLLOUT_NOT_CONFIGURED", "ROLLOUT_POLICY_NOT_CHANGEABLE"})
    public ApiResponse<CampaignDetailResponse> changeRolloutPolicy(
            @PathVariable Long campaignId, @Valid @RequestBody ChangeRolloutPolicyRequest request) {
        return ApiResponse.success(
                CampaignDetailResponse.from(rolloutPolicyChangeService.changePolicy(campaignId, request.toCommand())));
    }

    /**
     * 캠페인을 삭제한다. 비활성 캠페인만 지우며 되돌릴 수 없다. 진행 중(활성·일시 중지)인 캠페인은 먼저 비활성으로 바꾼다. 함께 지우는
     * 데이터는 {@link CampaignDeletionService} 를 따른다. (#239, #274)
     *
     * @param campaignId 캠페인 ID
     * @return 200 과 data 가 null 인 공통 응답. 활성·일시 중지면 409 CAMPAIGN_IN_PROGRESS
     */
    @DeleteMapping("/{campaignId}")
    @ApiErrorCodes(
            type = CampaignErrorCode.class,
            codes = {"CAMPAIGN_NOT_FOUND", "CAMPAIGN_IN_PROGRESS"})
    public ApiResponse<Void> delete(@PathVariable Long campaignId) {
        campaignDeletionService.delete(campaignId);
        return ApiResponse.success(null);
    }
}
