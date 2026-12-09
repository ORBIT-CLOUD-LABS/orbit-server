package com.orbit.server.domain.artifact.domain;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;

/**
 * 파일 해시·크기·서명이 아니라 차종·버전만 중요한 테스트에서 쓰는 Artifact. 캠페인이 가리킬 Artifact 를 미리 저장해 두는 용도다.
 *
 * <p>파일 값이 의미 있는 테스트(매니페스트 응답, 서명 대상 등)는 이 픽스처를 쓰지 않고 값을 직접 적는다.
 */
public final class ArtifactFixture {

    private ArtifactFixture() {}

    /**
     * @param model 차종
     * @param version 버전
     * @return 해시 {@code "a" x 64}·크기 1바이트·차종·버전의 Origin 경로 파일과 {@link ArtifactSignatureFixture#SIGNATURE}
     *     서명을 가진 Artifact
     */
    public static Artifact of(String model, String version) {
        ArtifactRelease release = new ArtifactRelease(model, version);
        return new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
    }
}
