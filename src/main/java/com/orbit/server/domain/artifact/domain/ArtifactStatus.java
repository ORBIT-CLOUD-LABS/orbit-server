package com.orbit.server.domain.artifact.domain;

/**
 * Origin 파일을 배포에 쓸 수 있는지 나타낸다. (#220)
 *
 * <p>{@code REVOKED} 는 되돌리지 않는 종료 상태다. 잘못 배포한 파일을 다시 쓰지 않도록, 복구는 정상 버전 내용을 더 높은 버전으로 다시
 * 등록해 새 캠페인으로 배포한다.
 */
public enum ArtifactStatus {
    AVAILABLE,
    REVOKED
}
