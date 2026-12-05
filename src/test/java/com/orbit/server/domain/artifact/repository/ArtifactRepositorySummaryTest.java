package com.orbit.server.domain.artifact.repository;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.domain.ArtifactRevocation;
import com.orbit.server.domain.artifact.domain.ArtifactStatus;
import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import java.time.Instant;
import java.util.List;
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
class ArtifactRepositorySummaryTest {

    private static final String SHA256 = "a".repeat(64);
    private static final long SIZE_BYTES = 1024;

    @Autowired
    private ArtifactRepository artifactRepository;

    @Test
    @DisplayName("ORIGIN-REQ-001: 전체 목록을 최근 등록한 순서로 조회한다")
    void findAllInLatestOrder() {
        Artifact first = save(new ArtifactRelease("model-a", "1.0.0"));
        Artifact second = save(new ArtifactRelease("model-b", "1.0.0"));

        List<ArtifactSummary> summaries = artifactRepository.findAllSummaries();

        assertThat(summaries).extracting(ArtifactSummary::artifactId).containsExactly(second.getId(), first.getId());
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: 차종으로 필터링하면 그 차종의 파일만 최근 등록한 순서로 조회한다")
    void findAllByModelInLatestOrder() {
        Artifact older = save(new ArtifactRelease("model-a", "1.0.0"));
        save(new ArtifactRelease("model-b", "1.0.0"));
        Artifact newer = save(new ArtifactRelease("model-a", "1.0.1"));

        List<ArtifactSummary> summaries = artifactRepository.findSummariesByModel("model-a");

        assertThat(summaries).extracting(ArtifactSummary::artifactId).containsExactly(newer.getId(), older.getId());
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: 조회 결과에 파일 정보와 펌웨어 서명, 등록 시각을 담는다")
    void summaryContainsFileInfo() {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.0.0");
        Artifact artifact = save(release);

        ArtifactSummary summary = artifactRepository.findAllSummaries().getFirst();

        assertThat(summary)
                .usingRecursiveComparison()
                .ignoringFields("createdAt")
                .isEqualTo(new ArtifactSummary(
                        artifact.getId(),
                        "model-a",
                        "1.0.0",
                        SIZE_BYTES,
                        SHA256,
                        release.originPath(),
                        SIGNATURE.signature(),
                        SIGNATURE.keyId(),
                        null,
                        ArtifactStatus.AVAILABLE,
                        null,
                        null));
        assertThat(summary.createdAt()).isNotNull();
    }

    @Test
    @DisplayName("#220: 폐기한 파일은 폐기 상태와 시각·사유를 담아 조회한다")
    void summaryContainsRevocation() {
        Artifact artifact = save(new ArtifactRelease("model-a", "1.0.0"));
        ArtifactRevocation revocation = new ArtifactRevocation(Instant.parse("2026-12-05T01:00:00Z"), "부팅 실패");
        artifact.revoke(revocation);
        artifactRepository.flush();

        assertThat(artifactRepository.findSummaryById(artifact.getId())).hasValueSatisfying(summary -> {
            assertThat(summary.revoked()).isTrue();
            assertThat(summary.revokedAt()).isEqualTo(revocation.revokedAt());
            assertThat(summary.revokeReason()).isEqualTo(revocation.reason());
        });
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: 해당 차종의 파일이 없으면 빈 목록을 조회한다")
    void emptyWhenNoArtifactOfModel() {
        save(new ArtifactRelease("model-a", "1.0.0"));

        assertThat(artifactRepository.findSummariesByModel("model-b")).isEmpty();
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: ID 로 파일을 조회한다")
    void findById() {
        save(new ArtifactRelease("model-a", "1.0.0"));
        Artifact target = save(new ArtifactRelease("model-a", "1.0.1"));

        assertThat(artifactRepository.findSummaryById(target.getId()))
                .map(ArtifactSummary::version)
                .contains("1.0.1");
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 해당 ID 의 파일이 없으면 빈 값을 조회한다")
    void emptyWhenNoArtifactOfId() {
        Artifact artifact = save(new ArtifactRelease("model-a", "1.0.0"));

        assertThat(artifactRepository.findSummaryById(artifact.getId() + 1)).isEmpty();
    }

    // 보조 API(제안)라 요구사항 ID 가 없다
    @Test
    @DisplayName("캠페인 목록: 여러 ID 의 파일을 한 번에 조회하고 없는 ID 는 뺀다")
    void findAllByIds() {
        Artifact first = save(new ArtifactRelease("model-a", "1.0.0"));
        save(new ArtifactRelease("model-a", "1.0.1"));
        Artifact third = save(new ArtifactRelease("model-b", "2.0.0"));

        List<ArtifactSummary> summaries =
                artifactRepository.findSummariesByIds(List.of(first.getId(), third.getId(), -1L));

        assertThat(summaries).extracting(ArtifactSummary::version).containsExactlyInAnyOrder("1.0.0", "2.0.0");
    }

    @Test
    @DisplayName("캠페인 목록: ID 를 주지 않으면 빈 목록을 조회한다")
    void emptyWhenNoIds() {
        save(new ArtifactRelease("model-a", "1.0.0"));

        assertThat(artifactRepository.findSummariesByIds(List.of())).isEmpty();
    }

    private Artifact save(ArtifactRelease release) {
        return artifactRepository.save(
                new Artifact(release, new ArtifactFile(SHA256, SIZE_BYTES, release.originPath()), SIGNATURE));
    }
}
