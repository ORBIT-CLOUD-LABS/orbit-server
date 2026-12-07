package com.orbit.server.domain.artifact.repository;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.domain.ArtifactRevocation;
import com.orbit.server.domain.artifact.domain.ArtifactStatus;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class ArtifactRepositoryTest {

    private static final ArtifactRelease RELEASE = new ArtifactRelease("model-a", "1.0.0");

    @Autowired
    private ArtifactRepository artifactRepository;

    @Autowired
    private EntityManager em;

    @Test
    @DisplayName("ORIGIN-POL-001: 차종에 등록된 버전을 입력한 표기 그대로 읽는다")
    void findsVersionsOfModelAsEntered() {
        artifactRepository.save(artifactOf(RELEASE));
        artifactRepository.save(artifactOf(new ArtifactRelease("model-a", "1.0")));
        artifactRepository.save(artifactOf(new ArtifactRelease("model-b", "2.0.0")));

        assertThat(artifactRepository.findVersionsByModel("model-a")).containsExactlyInAnyOrder("1.0.0", "1.0");
    }

    @Test
    @DisplayName("ORIGIN-POL-001: 차종에 등록된 버전이 없으면 빈 목록이다")
    void findsNoVersionsOfUnknownModel() {
        artifactRepository.save(artifactOf(RELEASE));

        assertThat(artifactRepository.findVersionsByModel("model-z")).isEmpty();
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 저장된 파일을 잠그면 그 ID 를 돌려준다")
    void locksSavedArtifact() {
        Artifact artifact = artifactRepository.save(artifactOf(RELEASE));

        assertThat(artifactRepository.lockById(artifact.getId())).contains(artifact.getId());
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 없는 파일을 잠그려 하면 빈 값을 돌려준다")
    void lockReturnsEmptyWhenArtifactNotFound() {
        Artifact artifact = artifactRepository.save(artifactOf(RELEASE));

        assertThat(artifactRepository.lockById(artifact.getId() + 1)).isEmpty();
    }

    @Test
    @DisplayName("ORIGIN-POL-001: 펌웨어 서명과 키 버전을 함께 저장하고 읽는다")
    void storesSignature() {
        Artifact artifact = artifactRepository.save(artifactOf(RELEASE));
        // 저장한 객체가 아니라 DB 에서 다시 읽은 값을 확인한다
        em.flush();
        em.clear();

        assertThat(artifactRepository.findById(artifact.getId()))
                .hasValueSatisfying(found -> assertThat(found.getSignature()).isEqualTo(SIGNATURE));
    }

    @Test
    @DisplayName("#220: 폐기한 파일의 상태와 폐기 시각·사유를 저장하고 읽는다")
    void storesRevocation() {
        Artifact artifact = artifactRepository.save(artifactOf(RELEASE));
        ArtifactRevocation revocation = new ArtifactRevocation(Instant.parse("2026-12-05T01:00:00Z"), "부팅 실패");
        artifact.revoke(revocation);
        em.flush();
        em.clear();

        assertThat(artifactRepository.findById(artifact.getId())).hasValueSatisfying(found -> {
            assertThat(found.getStatus()).isEqualTo(ArtifactStatus.REVOKED);
            assertThat(found.getRevocation()).contains(revocation);
        });
    }

    @Test
    @DisplayName("#220: 폐기하지 않은 파일은 폐기 정보 없이 읽는다")
    void readsAvailableWithoutRevocation() {
        Artifact artifact = artifactRepository.save(artifactOf(RELEASE));
        em.flush();
        em.clear();

        assertThat(artifactRepository.findById(artifact.getId())).hasValueSatisfying(found -> {
            assertThat(found.getStatus()).isEqualTo(ArtifactStatus.AVAILABLE);
            assertThat(found.getRevocation()).isEmpty();
        });
    }

    private Artifact artifactOf(ArtifactRelease release) {
        return new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
    }
}
