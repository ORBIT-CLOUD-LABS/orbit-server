package com.orbit.server.domain.artifact.service;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.domain.event.ArtifactDeleted;
import com.orbit.server.domain.artifact.exception.ArtifactErrorCode;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.global.error.BusinessException;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

/** 삭제가 DB 에 반영되고 이벤트로 이어지는지, 캠페인이 쓰는 파일은 거부하는지 실제 DB 로 확인한다. (#239) */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
class ArtifactDeletionServiceTest {

    private static final Instant START_AT = Instant.parse("2026-10-01T00:00:00Z");

    @Autowired
    private ArtifactDeletionService service;

    @Autowired
    private ArtifactRepository artifactRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ApplicationEvents events;

    @Test
    @DisplayName("#239: 캠페인이 쓰지 않는 파일을 삭제하면 행을 지우고 Origin 파일 위치를 담은 삭제 이벤트를 발행한다")
    void deletesArtifact() {
        // given
        Artifact artifact = save("1.0.0");

        // when
        service.delete(artifact.getId());

        // then
        assertThat(artifactRepository.existsById(artifact.getId())).isFalse();
        assertThat(events.stream(ArtifactDeleted.class))
                .containsExactly(new ArtifactDeleted(artifact.getId(), artifact.getFile()));
    }

    @Test
    @DisplayName("#239: 다른 파일은 지우지 않는다")
    void keepsOtherArtifacts() {
        // given
        Artifact artifact = save("1.0.0");
        Artifact other = save("1.0.1");

        // when
        service.delete(artifact.getId());

        // then
        assertThat(artifactRepository.existsById(other.getId())).isTrue();
    }

    @Test
    @DisplayName("#239: 캠페인이 쓰는 파일이면 ARTIFACT_IN_USE 로 거부하고 이벤트를 발행하지 않는다")
    void rejectsArtifactInUse() {
        // given
        Artifact artifact = save("1.0.0");
        persistCampaign(artifact.getId());

        // when & then
        assertThatThrownBy(() -> service.delete(artifact.getId()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ArtifactErrorCode.ARTIFACT_IN_USE);
        assertThat(events.stream(ArtifactDeleted.class)).isEmpty();
    }

    @Test
    @DisplayName("#239: 없는 파일이면 ARTIFACT_NOT_FOUND 로 거부하고 이벤트를 발행하지 않는다")
    void rejectsUnknownArtifact() {
        assertThatThrownBy(() -> service.delete(Long.MAX_VALUE))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ArtifactErrorCode.ARTIFACT_NOT_FOUND);
        assertThat(events.stream(ArtifactDeleted.class)).isEmpty();
    }

    private Artifact save(String version) {
        ArtifactRelease release = new ArtifactRelease("model-a", version);
        return artifactRepository.save(
                new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE));
    }

    private void persistCampaign(Long artifactId) {
        CampaignCondition condition = new CampaignCondition(
                new CampaignTarget("model-a", null, null, null),
                VersionRange.unbounded(),
                new CampaignPeriod(START_AT, START_AT.plus(Duration.ofDays(7))));
        entityManager.persist(new Campaign(new CampaignName("campaign"), artifactId, condition));
        entityManager.flush();
    }
}
