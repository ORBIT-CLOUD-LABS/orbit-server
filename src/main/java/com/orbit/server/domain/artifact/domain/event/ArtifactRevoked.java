package com.orbit.server.domain.artifact.domain.event;

/**
 * 관리자가 Origin 파일을 폐기했다. 캠페인 컨텍스트가 받아 이 파일을 배포하던 캠페인을 끝낸다. (#220)
 *
 * <p>이미 폐기한 파일을 다시 폐기해도 발행한다. 앞선 처리에서 캠페인을 끝내지 못했으면 폐기를 재시도해 다시 처리하게 하기 위해서다.
 *
 * @param artifactId 폐기한 Artifact ID
 */
public record ArtifactRevoked(Long artifactId) {}
