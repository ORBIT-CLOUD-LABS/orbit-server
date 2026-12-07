package com.orbit.server.domain.artifact.dto.response;

import com.orbit.server.domain.artifact.domain.ArtifactStatus;
import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import java.time.Instant;

/**
 * Origin 파일 목록의 한 항목.
 *
 * @param artifactId Artifact 의 ID. 캠페인 등록 때 쓴다
 * @param model 차종
 * @param version 소프트웨어 버전
 * @param fileSize 파일 크기(byte)
 * @param sha256 파일의 SHA-256
 * @param path Origin 경로
 * @param keyId 서명 키 버전. 서명({@code signature})은 매니페스트로만 내려주므로 넣지 않는다
 * @param createdAt 등록 시각
 * @param status 배포에 쓸 수 있는지. 폐기({@code REVOKED})한 파일로는 캠페인을 등록할 수 없다
 * @param revokedAt 폐기한 시각. 폐기하지 않았으면 null
 * @param revokeReason 폐기 사유. 폐기하지 않았으면 null
 */
public record ArtifactSummaryResponse(
        Long artifactId,
        String model,
        String version,
        long fileSize,
        String sha256,
        String path,
        String keyId,
        Instant createdAt,
        ArtifactStatus status,
        Instant revokedAt,
        String revokeReason) {

    static ArtifactSummaryResponse from(ArtifactSummary summary) {
        return new ArtifactSummaryResponse(
                summary.artifactId(),
                summary.model(),
                summary.version(),
                summary.fileSize(),
                summary.sha256(),
                summary.path(),
                summary.keyId(),
                summary.createdAt(),
                summary.status(),
                summary.revokedAt(),
                summary.revokeReason());
    }
}
