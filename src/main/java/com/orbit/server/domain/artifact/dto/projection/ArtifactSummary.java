package com.orbit.server.domain.artifact.dto.projection;

import com.orbit.server.domain.artifact.domain.ArtifactStatus;
import java.time.Instant;

/**
 * 캠페인 등록 때 고를 수 있도록 보여 주는 Origin 파일 정보. (ORIGIN-REQ-001)
 *
 * <p>목록에 필요한 컬럼만 읽고 다른 컨텍스트에 엔티티 대신 전달하기 위해 DB 에서 바로 이 형태로 읽는다.
 *
 * @param artifactId Artifact 의 ID. 캠페인 등록 때 이 값으로 파일을 고른다
 * @param model 차종
 * @param version 소프트웨어 버전
 * @param fileSize 파일 크기(byte)
 * @param sha256 파일의 SHA-256
 * @param path Origin 경로
 * @param signature 등록 때 검증한 펌웨어 서명(64바이트의 base64). 매니페스트로만 내려주고 관리자 목록·상세 응답에는 넣지 않는다
 * @param keyId 서명 키 버전
 * @param createdAt 등록 시각
 * @param status 배포에 쓸 수 있는지 (#220)
 * @param revokedAt 폐기한 시각. 폐기하지 않았으면 null
 * @param revokeReason 폐기 사유. 폐기하지 않았으면 null
 */
public record ArtifactSummary(
        Long artifactId,
        String model,
        String version,
        long fileSize,
        String sha256,
        String path,
        String signature,
        String keyId,
        Instant createdAt,
        ArtifactStatus status,
        Instant revokedAt,
        String revokeReason) {

    /**
     * 다른 컨텍스트가 Artifact 의 상태 값을 몰라도 폐기 여부를 판정하도록 둔다.
     *
     * @return 폐기했으면 true
     */
    public boolean revoked() {
        return status == ArtifactStatus.REVOKED;
    }
}
