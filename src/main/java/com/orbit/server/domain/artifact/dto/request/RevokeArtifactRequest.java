package com.orbit.server.domain.artifact.dto.request;

import com.orbit.server.domain.artifact.domain.ArtifactRevocation;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Origin 파일 폐기 요청. (#220)
 *
 * @param reason 폐기 사유. 200자 이하
 */
public record RevokeArtifactRequest(
        @NotBlank @Size(max = ArtifactRevocation.REASON_MAX_LENGTH)
        String reason) {}
