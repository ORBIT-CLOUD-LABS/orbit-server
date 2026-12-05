package com.orbit.server.domain.artifact.service;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.domain.ArtifactStatus;
import com.orbit.server.domain.artifact.domain.event.ArtifactRevoked;
import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import com.orbit.server.domain.artifact.exception.ArtifactErrorCode;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.global.error.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

/** 폐기가 DB 에 반영되고 응답·이벤트로 이어지는지 실제 DB 로 확인한다. (#220) */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
class ArtifactRevocationServiceTest {

    private static final String REASON = "부팅 후 CAN 통신 오류";

    @Autowired
    private ArtifactRevocationService service;

    @Autowired
    private ArtifactRepository artifactRepository;

    @Autowired
    private ApplicationEvents events;

    @Test
    @DisplayName("#220: 파일을 폐기하면 폐기 상태·시각·사유를 응답하고 폐기 이벤트를 발행한다")
    void revokes() {
        Artifact artifact = save();

        ArtifactSummary revoked = service.revoke(artifact.getId(), REASON);

        assertThat(revoked.status()).isEqualTo(ArtifactStatus.REVOKED);
        assertThat(revoked.revokedAt()).isNotNull();
        assertThat(revoked.revokeReason()).isEqualTo(REASON);
        assertThat(events.stream(ArtifactRevoked.class)).containsExactly(new ArtifactRevoked(artifact.getId()));
    }

    @Test
    @DisplayName("#220: 이미 폐기한 파일을 다시 폐기하면 처음 폐기 정보를 응답하고 이벤트를 다시 발행한다")
    void keepsFirstRevocationOnRetry() {
        Artifact artifact = save();
        ArtifactSummary first = service.revoke(artifact.getId(), REASON);

        ArtifactSummary second = service.revoke(artifact.getId(), "다른 사유");

        assertThat(second.revokedAt()).isEqualTo(first.revokedAt());
        assertThat(second.revokeReason()).isEqualTo(REASON);
        assertThat(events.stream(ArtifactRevoked.class)).hasSize(2);
    }

    @Test
    @DisplayName("#220: 폐기할 파일이 없으면 ARTIFACT_NOT_FOUND 로 실패하고 이벤트를 발행하지 않는다")
    void failsWhenArtifactNotFound() {
        Artifact artifact = save();

        assertThatThrownBy(() -> service.revoke(artifact.getId() + 1, REASON))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ArtifactErrorCode.ARTIFACT_NOT_FOUND);
        assertThat(events.stream(ArtifactRevoked.class)).isEmpty();
    }

    private Artifact save() {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.0.0");
        return artifactRepository.save(
                new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE));
    }
}
