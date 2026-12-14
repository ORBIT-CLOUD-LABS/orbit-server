package com.orbit.server.domain.campaign.service;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFixture;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignFixture;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.dto.result.CdnBlocklist;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.global.logging.LogKeyValueCaptor;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
class CdnBlocklistServiceTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final CampaignPeriod PERIOD = new CampaignPeriod(START, START.plus(Duration.ofDays(1)));
    private static final String BLOCKLIST_LOG = "CDN 차단 목록을 만들었습니다";

    @Autowired
    private CdnBlocklistService service;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private EntityManager em;

    @Test
    @DisplayName("#209: 활성 캠페인이 하나도 쓰지 않는 파일의 경로만 차단한다")
    void blocksArtifactsWithoutActiveCampaign() {
        Artifact active = persistArtifact("1.0.1");
        Artifact paused = persistArtifact("1.0.2");
        Artifact unused = persistArtifact("1.0.3");
        Artifact sharedWithActive = persistArtifact("1.0.4");
        register(active);
        register(paused).changeStatus(CampaignStatus.PAUSED, START);
        register(sharedWithActive).changeStatus(CampaignStatus.INACTIVE, START);
        register(sharedWithActive);
        em.flush();

        CdnBlocklist blocklist = service.getBlocklist();

        assertThat(blocklist.blockedPaths()).containsExactlyInAnyOrder(pathOf(paused), pathOf(unused));
    }

    @Test
    @DisplayName("#255: 내려준 목록의 version 과 차단 경로 수를 DEBUG 로 남긴다")
    void logsVersionAndBlockedPathCountAtDebug() {
        persistArtifact("1.0.1");
        persistArtifact("1.0.2");
        em.flush();

        try (LogKeyValueCaptor logs = LogKeyValueCaptor.of(CdnBlocklistService.class)) {
            CdnBlocklist blocklist = service.getBlocklist();

            assertThat(logs.levelOf(BLOCKLIST_LOG)).isEqualTo(Level.DEBUG);
            assertThat(blocklist.blockedPaths()).hasSize(2);
            assertThat(logs.formattedMessageOf(BLOCKLIST_LOG))
                    .endsWith("version=" + blocklist.version() + ", 차단 경로=2건");
        }
    }

    @Test
    @DisplayName("#209: 캠페인을 중단하면 version 이 오르고 그 파일 경로가 차단 목록에 들어간다")
    void blocksPathAndRaisesVersionWhenCampaignStops() {
        Artifact artifact = persistArtifact("1.0.1");
        Campaign campaign = register(artifact);
        em.flush();
        CdnBlocklist before = service.getBlocklist();
        // DB 가 채우는 등록 시각보다 늦도록 미래 시각으로 중단한다
        Instant stoppedAt = Instant.now().plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.MILLIS);

        campaign.changeStatus(CampaignStatus.PAUSED, stoppedAt);
        em.flush();
        CdnBlocklist after = service.getBlocklist();

        assertThat(before.blockedPaths()).isEmpty();
        assertThat(after.blockedPaths()).containsExactly(pathOf(artifact));
        assertThat(after.version()).isEqualTo(stoppedAt.toEpochMilli()).isGreaterThan(before.version());
    }

    @Test
    @DisplayName("#209: 파일만 등록해도 그 등록 시각을 version 으로 쓴다")
    void usesArtifactRegistrationAsVersion() {
        Artifact artifact = persistArtifact("1.0.1");
        em.flush();
        em.refresh(artifact);

        assertThat(service.getBlocklist().version())
                .isEqualTo(artifact.getCreatedAt().toEpochMilli());
    }

    @Test
    @DisplayName("#209: 파일과 캠페인이 없으면 빈 목록과 version 0 이다")
    void emptyWithoutArtifacts() {
        assertThat(service.getBlocklist()).isEqualTo(new CdnBlocklist(0L, List.of()));
    }

    private Artifact persistArtifact(String version) {
        Artifact artifact = ArtifactFixture.of("model-a", version);
        em.persist(artifact);
        return artifact;
    }

    private Campaign register(Artifact artifact) {
        return campaignRepository.save(CampaignFixture.campaign(artifact.getId(), PERIOD));
    }

    private static String pathOf(Artifact artifact) {
        return artifact.getFile().path();
    }
}
