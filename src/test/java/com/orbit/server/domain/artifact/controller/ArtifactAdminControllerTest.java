package com.orbit.server.domain.artifact.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.domain.ArtifactStatus;
import com.orbit.server.domain.artifact.dto.command.RegisterArtifactCommand;
import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import com.orbit.server.domain.artifact.dto.result.ArtifactRegistrationResult;
import com.orbit.server.domain.artifact.exception.ArtifactErrorCode;
import com.orbit.server.domain.artifact.exception.OriginUploadException;
import com.orbit.server.domain.artifact.service.ArtifactDeletionService;
import com.orbit.server.domain.artifact.service.ArtifactQueryService;
import com.orbit.server.domain.artifact.service.ArtifactRegistrationService;
import com.orbit.server.domain.artifact.service.ArtifactRevocationService;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.error.CommonErrorCode;
import com.orbit.server.global.error.GlobalExceptionHandler;
import com.orbit.server.global.response.SuccessCode;
import java.io.IOException;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ArtifactAdminControllerTest {

    private static final String URL = "/api/v1/admin/artifacts";
    private static final String SHA256 = "a".repeat(64);
    private static final String PATH = "/firmware/model-a/1.0.0/firmware.bin";
    private static final String CREATED_AT = "2026-10-11T07:00:00.123Z";
    private static final String REVOKED_AT = "2026-12-05T01:00:00.456Z";
    private static final String REVOKE_REASON = "부팅 후 CAN 통신 오류";
    private static final MockMultipartFile FILE = new MockMultipartFile("file", "firmware.bin", null, new byte[] {1});
    // 서명 검증은 서비스가 하므로 형식만 맞는 값을 쓴다
    private static final String SIGNATURE = Base64.getEncoder().encodeToString(new byte[64]);

    private ArtifactRegistrationService artifactRegistrationService;
    private ArtifactQueryService artifactQueryService;
    private ArtifactRevocationService artifactRevocationService;
    private ArtifactDeletionService artifactDeletionService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        artifactRegistrationService = mock(ArtifactRegistrationService.class);
        artifactQueryService = mock(ArtifactQueryService.class);
        artifactRevocationService = mock(ArtifactRevocationService.class);
        artifactDeletionService = mock(ArtifactDeletionService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new ArtifactAdminController(
                        artifactRegistrationService,
                        artifactQueryService,
                        artifactRevocationService,
                        artifactDeletionService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: 차종으로 필터링한 파일 목록을 키 버전과 함께 200 으로 응답하고 서명은 응답하지 않는다")
    void respondsArtifactsOfModel() throws Exception {
        given(artifactQueryService.findAll("model-a")).willReturn(List.of(summary()));

        mockMvc.perform(get(URL).param("model", "model-a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.artifacts.length()").value(1))
                .andExpect(jsonPath("$.data.artifacts[0].artifactId").value(1))
                .andExpect(jsonPath("$.data.artifacts[0].model").value("model-a"))
                .andExpect(jsonPath("$.data.artifacts[0].version").value("1.0.0"))
                .andExpect(jsonPath("$.data.artifacts[0].fileSize").value(1))
                .andExpect(jsonPath("$.data.artifacts[0].sha256").value(SHA256))
                .andExpect(jsonPath("$.data.artifacts[0].path").value(PATH))
                .andExpect(jsonPath("$.data.artifacts[0].keyId").value("v1"))
                .andExpect(jsonPath("$.data.artifacts[0].signature").doesNotExist())
                .andExpect(jsonPath("$.data.artifacts[0].createdAt").value(CREATED_AT))
                .andExpect(jsonPath("$.data.artifacts[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.artifacts[0].revokedAt").isEmpty())
                .andExpect(jsonPath("$.data.artifacts[0].revokeReason").isEmpty());
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: 차종 없이 요청하면 전체 목록을 조회한다")
    void findsAllWithoutModel() throws Exception {
        given(artifactQueryService.findAll(null)).willReturn(List.of());

        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.artifacts").isEmpty());
        verify(artifactQueryService).findAll(null);
    }

    // 보조 API(제안)라 요구사항 ID 가 없다
    @Test
    @DisplayName("Origin 파일 상세: 파일 한 건의 해시·경로·키 버전을 200 으로 응답하고 서명은 응답하지 않는다")
    void respondsArtifactDetail() throws Exception {
        given(artifactQueryService.getById(1L)).willReturn(summary());

        mockMvc.perform(get(URL + "/{artifactId}", 1L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data.artifactId").value(1))
                .andExpect(jsonPath("$.data.model").value("model-a"))
                .andExpect(jsonPath("$.data.version").value("1.0.0"))
                .andExpect(jsonPath("$.data.fileSize").value(1))
                .andExpect(jsonPath("$.data.sha256").value(SHA256))
                .andExpect(jsonPath("$.data.path").value(PATH))
                .andExpect(jsonPath("$.data.keyId").value("v1"))
                .andExpect(jsonPath("$.data.signature").doesNotExist())
                .andExpect(jsonPath("$.data.createdAt").value(CREATED_AT))
                .andExpect(jsonPath("$.data.status").value("AVAILABLE"));
    }

    @Test
    @DisplayName("Origin 파일 상세: 파일이 없으면 404 ARTIFACT_NOT_FOUND 로 응답한다")
    void respondsArtifactNotFound() throws Exception {
        given(artifactQueryService.getById(1L)).willThrow(new BusinessException(ArtifactErrorCode.ARTIFACT_NOT_FOUND));

        mockMvc.perform(get(URL + "/{artifactId}", 1L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ArtifactErrorCode.ARTIFACT_NOT_FOUND.getCode()));
    }

    @Test
    @DisplayName("#220: 파일을 폐기하면 200 과 폐기 상태·시각·사유를 응답한다")
    void respondsRevokedArtifact() throws Exception {
        given(artifactRevocationService.revoke(1L, REVOKE_REASON)).willReturn(revokedSummary());

        revoke(1L, "{\"reason\":\"" + REVOKE_REASON + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.data.artifactId").value(1))
                .andExpect(jsonPath("$.data.status").value("REVOKED"))
                .andExpect(jsonPath("$.data.revokedAt").value(REVOKED_AT))
                .andExpect(jsonPath("$.data.revokeReason").value(REVOKE_REASON));
    }

    @Test
    @DisplayName("#220: 폐기할 파일이 없으면 404 ARTIFACT_NOT_FOUND 로 응답한다")
    void respondsArtifactNotFoundOnRevoke() throws Exception {
        given(artifactRevocationService.revoke(1L, REVOKE_REASON))
                .willThrow(new BusinessException(ArtifactErrorCode.ARTIFACT_NOT_FOUND));

        revoke(1L, "{\"reason\":\"" + REVOKE_REASON + "\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ArtifactErrorCode.ARTIFACT_NOT_FOUND.getCode()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"reason\":\" \"}"})
    @DisplayName("#220: 폐기 사유가 없거나 비어 있으면 400 INVALID_INPUT 으로 응답하고 폐기하지 않는다")
    void rejectsBlankRevokeReason(String body) throws Exception {
        revoke(1L, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));
        verify(artifactRevocationService, never()).revoke(any(), any());
    }

    @Test
    @DisplayName("#220: 폐기 사유가 200자를 넘으면 400 INVALID_INPUT 으로 응답하고 폐기하지 않는다")
    void rejectsTooLongRevokeReason() throws Exception {
        revoke(1L, "{\"reason\":\"" + "가".repeat(201) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));
        verify(artifactRevocationService, never()).revoke(any(), any());
    }

    @Test
    @DisplayName("Origin 파일 상세: ID 가 숫자가 아니면 400 INVALID_INPUT 으로 응답한다")
    void rejectsNonNumericArtifactId() throws Exception {
        mockMvc.perform(get(URL + "/{artifactId}", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));
        verify(artifactQueryService, never()).getById(any());
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: 파일을 등록하면 201 과 ID·크기·해시·경로·키 버전을 응답하고 서명은 응답하지 않는다")
    void respondsCreated() throws Exception {
        given(artifactRegistrationService.register(any()))
                .willReturn(new ArtifactRegistrationResult(1L, 1, SHA256, PATH, "v1"));

        mockMvc.perform(validRequest().param("sha256", SHA256))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value(SuccessCode.CREATED.getCode()))
                .andExpect(jsonPath("$.data.artifactId").value(1))
                .andExpect(jsonPath("$.data.fileSize").value(1))
                .andExpect(jsonPath("$.data.sha256").value(SHA256))
                .andExpect(jsonPath("$.data.path").value(PATH))
                .andExpect(jsonPath("$.data.keyId").value("v1"))
                .andExpect(jsonPath("$.data.signature").doesNotExist());

        ArgumentCaptor<RegisterArtifactCommand> command = ArgumentCaptor.forClass(RegisterArtifactCommand.class);
        verify(artifactRegistrationService).register(command.capture());
        assertThat(command.getValue().release()).isEqualTo(new ArtifactRelease("model-a", "1.0.0"));
        assertThat(command.getValue().findExpectedSha256()).contains(SHA256);
        assertThat(command.getValue().signature()).isEqualTo(SIGNATURE);
        assertThat(command.getValue().keyId()).isEqualTo("v1");
    }

    @Test
    @DisplayName("ORIGIN-POL-001: 서명·키 버전이 없어도 400 으로 막지 않고 서명 검증에 넘겨 422 로 응답하게 한다")
    void passesMissingSignatureToVerification() throws Exception {
        given(artifactRegistrationService.register(any()))
                .willThrow(new BusinessException(ArtifactErrorCode.SIGNATURE_INVALID));

        mockMvc.perform(multipart(URL).file(FILE).param("model", "model-a").param("version", "1.0.0"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value(ArtifactErrorCode.SIGNATURE_INVALID.getCode()));

        ArgumentCaptor<RegisterArtifactCommand> command = ArgumentCaptor.forClass(RegisterArtifactCommand.class);
        verify(artifactRegistrationService).register(command.capture());
        assertThat(command.getValue().signature()).isNull();
        assertThat(command.getValue().keyId()).isNull();
    }

    @Test
    @DisplayName("ORIGIN-POL-001: 서명 검증에 실패하면 원인을 구분하지 않고 422 SIGNATURE_INVALID 로 응답한다")
    void respondsSignatureInvalid() throws Exception {
        given(artifactRegistrationService.register(any()))
                .willThrow(new BusinessException(ArtifactErrorCode.SIGNATURE_INVALID));

        mockMvc.perform(validRequest())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value(ArtifactErrorCode.SIGNATURE_INVALID.getCode()))
                .andExpect(jsonPath("$.message").value(ArtifactErrorCode.SIGNATURE_INVALID.getMessage()));
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: 파일이 없으면 400 INVALID_INPUT 으로 응답한다")
    void rejectsMissingFile() throws Exception {
        mockMvc.perform(multipart(URL).param("model", "model-a").param("version", "1.0.0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));
        verify(artifactRegistrationService, never()).register(any());
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: 버전이 점으로 나눈 숫자 형식이 아니면 400 INVALID_INPUT 으로 응답한다")
    void rejectsNonDottedVersion() throws Exception {
        mockMvc.perform(multipart(URL).file(FILE).param("model", "model-a").param("version", "v1.0.0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));
        verify(artifactRegistrationService, never()).register(any());
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: SHA-256 형식이 틀리면 해시 불일치가 아닌 400 INVALID_INPUT 으로 응답한다")
    void rejectsMalformedSha256() throws Exception {
        mockMvc.perform(validRequest().param("sha256", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: 해시가 다르면 422 HASH_MISMATCH 로 응답한다")
    void respondsHashMismatch() throws Exception {
        given(artifactRegistrationService.register(any()))
                .willThrow(new BusinessException(ArtifactErrorCode.HASH_MISMATCH));

        mockMvc.perform(validRequest())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value(ArtifactErrorCode.HASH_MISMATCH.getCode()));
    }

    @Test
    @DisplayName("ORIGIN-POL-001: 같은 차종·버전이 있으면 409 ARTIFACT_VERSION_EXISTS 로 응답한다")
    void respondsVersionExists() throws Exception {
        given(artifactRegistrationService.register(any()))
                .willThrow(new BusinessException(ArtifactErrorCode.ARTIFACT_VERSION_EXISTS));

        mockMvc.perform(validRequest())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(ArtifactErrorCode.ARTIFACT_VERSION_EXISTS.getCode()));
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: Origin 업로드에 실패하면 502 ORIGIN_UPLOAD_FAILED 로 응답한다")
    void respondsOriginUploadFailed() throws Exception {
        given(artifactRegistrationService.register(any()))
                .willThrow(new OriginUploadException(new IOException("origin unavailable")));

        mockMvc.perform(validRequest())
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(ArtifactErrorCode.ORIGIN_UPLOAD_FAILED.getCode()));
    }

    @Test
    @DisplayName("#239: 파일 삭제: 삭제하고 data 가 null 인 200 공통 응답으로 응답한다")
    void deletesArtifact() throws Exception {
        mockMvc.perform(delete(URL + "/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data").isEmpty());

        verify(artifactDeletionService).delete(1L);
    }

    @Test
    @DisplayName("#239: 파일 삭제: 없는 파일이면 404 ARTIFACT_NOT_FOUND 로 응답한다")
    void respondsArtifactNotFoundOnDelete() throws Exception {
        willThrow(new BusinessException(ArtifactErrorCode.ARTIFACT_NOT_FOUND))
                .given(artifactDeletionService)
                .delete(1L);

        mockMvc.perform(delete(URL + "/1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ArtifactErrorCode.ARTIFACT_NOT_FOUND.getCode()));
    }

    @Test
    @DisplayName("#239: 파일 삭제: 캠페인이 쓰는 파일이면 409 ARTIFACT_IN_USE 로 응답한다")
    void respondsArtifactInUseOnDelete() throws Exception {
        willThrow(new BusinessException(ArtifactErrorCode.ARTIFACT_IN_USE))
                .given(artifactDeletionService)
                .delete(1L);

        mockMvc.perform(delete(URL + "/1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.code").value(ArtifactErrorCode.ARTIFACT_IN_USE.getCode()));
    }

    private static ArtifactSummary summary() {
        return summaryOf(ArtifactStatus.AVAILABLE, null, null);
    }

    private static ArtifactSummary revokedSummary() {
        return summaryOf(ArtifactStatus.REVOKED, Instant.parse(REVOKED_AT), REVOKE_REASON);
    }

    private static ArtifactSummary summaryOf(ArtifactStatus status, Instant revokedAt, String revokeReason) {
        return new ArtifactSummary(
                1L,
                "model-a",
                "1.0.0",
                1,
                SHA256,
                PATH,
                SIGNATURE,
                "v1",
                Instant.parse(CREATED_AT),
                status,
                revokedAt,
                revokeReason);
    }

    private ResultActions revoke(Long artifactId, String body) throws Exception {
        return mockMvc.perform(post(URL + "/{artifactId}/revoke", artifactId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private MockMultipartHttpServletRequestBuilder validRequest() {
        return multipart(URL)
                .file(FILE)
                .param("model", "model-a")
                .param("version", "1.0.0")
                .param("signature", SIGNATURE)
                .param("keyId", "v1");
    }
}
