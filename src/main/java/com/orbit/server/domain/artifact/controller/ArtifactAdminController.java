package com.orbit.server.domain.artifact.controller;

import com.orbit.server.domain.artifact.dto.request.RegisterArtifactRequest;
import com.orbit.server.domain.artifact.dto.request.RevokeArtifactRequest;
import com.orbit.server.domain.artifact.dto.response.ArtifactDetailResponse;
import com.orbit.server.domain.artifact.dto.response.ArtifactListResponse;
import com.orbit.server.domain.artifact.dto.response.ArtifactRegistrationResponse;
import com.orbit.server.domain.artifact.dto.result.ArtifactRegistrationResult;
import com.orbit.server.domain.artifact.exception.ArtifactErrorCode;
import com.orbit.server.domain.artifact.service.ArtifactDeletionService;
import com.orbit.server.domain.artifact.service.ArtifactQueryService;
import com.orbit.server.domain.artifact.service.ArtifactRegistrationService;
import com.orbit.server.domain.artifact.service.ArtifactRevocationService;
import com.orbit.server.global.error.CommonErrorCode;
import com.orbit.server.global.openapi.ApiErrorCodes;
import com.orbit.server.global.openapi.ApiTags;
import com.orbit.server.global.response.ApiResponse;
import com.orbit.server.global.response.SuccessCode;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 관리자용 Origin 파일 API. */
@Tag(name = ApiTags.ADMIN_ARTIFACT)
@RestController
@RequestMapping("/api/v1/admin/artifacts")
@RequiredArgsConstructor
public class ArtifactAdminController {

    private final ArtifactRegistrationService artifactRegistrationService;
    private final ArtifactQueryService artifactQueryService;
    private final ArtifactRevocationService artifactRevocationService;
    private final ArtifactDeletionService artifactDeletionService;

    /**
     * 업데이트 파일을 Origin 에 올리고 Artifact 로 등록한다. (ORIGIN-REQ-001 / ORIGIN-POL-001)
     *
     * @param request 파일, 차종, 버전, (선택) SHA-256, 펌웨어 서명과 키 버전
     * @return 201 과 등록한 Artifact 의 ID·크기·해시·경로·키 버전
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    // 공통 응답 타입 ApiResponse 와 이름이 같아 Swagger 어노테이션은 전체 이름으로 쓴다
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "201",
            description = "등록 성공",
            useReturnTypeSchema = true)
    @ApiErrorCodes(
            type = ArtifactErrorCode.class,
            codes = {"ARTIFACT_VERSION_EXISTS", "HASH_MISMATCH", "SIGNATURE_INVALID", "ORIGIN_UPLOAD_FAILED"})
    @ApiErrorCodes(
            type = CommonErrorCode.class,
            codes = {"CONTENT_TOO_LARGE"})
    public ResponseEntity<ApiResponse<ArtifactRegistrationResponse>> register(
            @Valid @ModelAttribute RegisterArtifactRequest request) {
        ArtifactRegistrationResult result = artifactRegistrationService.register(request.toCommand());
        return ResponseEntity.status(SuccessCode.CREATED.getStatus())
                .body(ApiResponse.success(SuccessCode.CREATED, ArtifactRegistrationResponse.from(result)));
    }

    /**
     * 캠페인 등록 때 고를 Origin 파일 목록을 조회한다. (ORIGIN-REQ-001)
     *
     * @param model 차종. 선택이며, 없으면 전체 목록을 응답한다
     * @return 200 과 최근 등록한 순서의 Origin 파일 목록
     */
    @GetMapping
    public ApiResponse<ArtifactListResponse> findAll(@RequestParam(required = false) String model) {
        return ApiResponse.success(ArtifactListResponse.from(artifactQueryService.findAll(model)));
    }

    /**
     * Origin 파일 한 건의 해시·경로를 조회한다.
     *
     * @param artifactId Artifact ID
     * @return 200 과 Origin 파일 정보. 없으면 404 ARTIFACT_NOT_FOUND
     */
    @GetMapping("/{artifactId}")
    @ApiErrorCodes(
            type = ArtifactErrorCode.class,
            codes = {"ARTIFACT_NOT_FOUND"})
    public ApiResponse<ArtifactDetailResponse> getById(@PathVariable Long artifactId) {
        return ApiResponse.success(ArtifactDetailResponse.from(artifactQueryService.getById(artifactId)));
    }

    /**
     * 잘못 배포한 Origin 파일을 폐기한다. 폐기한 파일은 매니페스트로 내려주지 않고 새 캠페인에 쓸 수 없으며, 이 파일을 배포하던 캠페인은
     * 비활성이 된다. 이미 폐기한 파일이면 처음 폐기 정보를 그대로 응답한다. (#220)
     *
     * @param artifactId Artifact ID
     * @param request 폐기 사유
     * @return 200 과 폐기한 파일 정보. 없으면 404 ARTIFACT_NOT_FOUND
     */
    @PostMapping("/{artifactId}/revoke")
    @ApiErrorCodes(
            type = ArtifactErrorCode.class,
            codes = {"ARTIFACT_NOT_FOUND"})
    public ApiResponse<ArtifactDetailResponse> revoke(
            @PathVariable Long artifactId, @Valid @RequestBody RevokeArtifactRequest request) {
        return ApiResponse.success(
                ArtifactDetailResponse.from(artifactRevocationService.revoke(artifactId, request.reason())));
    }

    /**
     * 캠페인에 쓰이지 않는 Origin 파일을 삭제한다. Origin 저장소의 파일도 함께 지우며 되돌릴 수 없다. 캠페인이 쓰는 파일은 캠페인을 먼저
     * 삭제해야 한다. (#239)
     *
     * @param artifactId Artifact ID
     */
    // 돌려줄 값이 없어 docs/spring-java/api.md 의 DELETE 규칙대로 본문 없는 204 로 응답한다. 실패는 그대로 ApiResponse 다
    @DeleteMapping("/{artifactId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiErrorCodes(
            type = ArtifactErrorCode.class,
            codes = {"ARTIFACT_NOT_FOUND", "ARTIFACT_IN_USE"})
    public void delete(@PathVariable Long artifactId) {
        artifactDeletionService.delete(artifactId);
    }
}
