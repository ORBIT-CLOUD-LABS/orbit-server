package com.orbit.server.domain.artifact.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.global.error.InvalidValueException;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ArtifactTest {

    private static final Instant REVOKED_AT = Instant.parse("2026-12-05T01:00:00Z");
    private static final ArtifactRevocation REVOCATION = new ArtifactRevocation(REVOKED_AT, "부팅 후 CAN 통신 오류");

    @Test
    @DisplayName("#220: 등록한 파일은 사용 가능 상태이고 폐기 정보가 없다")
    void startsAvailable() {
        Artifact artifact = newArtifact();

        assertThat(artifact.getStatus()).isEqualTo(ArtifactStatus.AVAILABLE);
        assertThat(artifact.isRevoked()).isFalse();
        assertThat(artifact.getRevocation()).isEmpty();
    }

    @Test
    @DisplayName("#220: 폐기하면 폐기 상태가 되고 시각과 사유를 남긴다")
    void revokes() {
        Artifact artifact = newArtifact();

        artifact.revoke(REVOCATION);

        assertThat(artifact.getStatus()).isEqualTo(ArtifactStatus.REVOKED);
        assertThat(artifact.isRevoked()).isTrue();
        assertThat(artifact.getRevocation()).contains(REVOCATION);
    }

    @Test
    @DisplayName("#220: 이미 폐기한 파일을 다시 폐기하면 처음 폐기 정보를 그대로 둔다")
    void keepsFirstRevocation() {
        Artifact artifact = newArtifact();
        artifact.revoke(REVOCATION);

        artifact.revoke(new ArtifactRevocation(REVOKED_AT.plusSeconds(60), "다른 사유"));

        assertThat(artifact.getRevocation()).contains(REVOCATION);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    @DisplayName("#220: 폐기 사유가 비어 있으면 거부한다")
    void rejectsBlankReason(String reason) {
        assertThatThrownBy(() -> new ArtifactRevocation(REVOKED_AT, reason)).isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("#220: 폐기 사유가 200자를 넘으면 거부한다")
    void rejectsTooLongReason() {
        assertThatThrownBy(() -> new ArtifactRevocation(REVOKED_AT, "가".repeat(201)))
                .isInstanceOf(InvalidValueException.class);
    }

    private static Artifact newArtifact() {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.0.0");
        return new Artifact(
                release, new ArtifactFile("a".repeat(64), 1, release.originPath()), ArtifactSignatureFixture.SIGNATURE);
    }
}
