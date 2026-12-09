package com.orbit.server.domain.artifact.service.listener;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.domain.artifact.service.ArtifactDeletionService;
import com.orbit.server.domain.artifact.service.OriginStorage;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.global.error.BusinessException;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 파일 삭제가 커밋된 뒤에만 Origin 파일을 지우는지 실제 커밋으로 확인한다. (#239) */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
// 커밋 뒤 동작을 확인하느라 트랜잭션 롤백에 기대지 않으므로 지운다. 캠페인 하위 테이블은 FK 의 ON DELETE CASCADE 로 함께 지워진다
@Sql(
        statements = {"DELETE FROM campaign", "DELETE FROM artifact"},
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class ArtifactDeletedListenerTest {

    private static final Instant START_AT = Instant.parse("2026-10-01T00:00:00Z");

    @MockitoBean
    private OriginStorage originStorage;

    @Autowired
    private ArtifactDeletionService artifactDeletionService;

    @Autowired
    private ArtifactRepository artifactRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("#239: 파일 삭제가 커밋되면 Origin 파일도 지운다")
    void deletesOriginFileAfterCommit() {
        Artifact artifact = save();

        artifactDeletionService.delete(artifact.getId());

        verify(originStorage).delete(artifact.getFile());
    }

    @Test
    @DisplayName("#239: 캠페인이 쓰는 파일이라 삭제하지 못하면 Origin 파일을 지우지 않는다")
    void keepsOriginFileWhenArtifactInUse() {
        Artifact artifact = save();
        saveCampaign(artifact.getId());

        assertThatThrownBy(() -> artifactDeletionService.delete(artifact.getId()))
                .isInstanceOf(BusinessException.class);

        verify(originStorage, never()).delete(any());
    }

    @Test
    @DisplayName("#239: 파일 삭제가 롤백되면 Origin 파일을 지우지 않는다")
    void keepsOriginFileWhenDeletionRolledBack() {
        Artifact artifact = save();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            artifactDeletionService.delete(artifact.getId());
            status.setRollbackOnly();
        });

        verify(originStorage, never()).delete(any());
    }

    private Artifact save() {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.0.0");
        return artifactRepository.save(
                new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE));
    }

    private void saveCampaign(Long artifactId) {
        CampaignCondition condition = new CampaignCondition(
                new CampaignTarget("model-a", null, null, null),
                VersionRange.unbounded(),
                new CampaignPeriod(START_AT, START_AT.plus(Duration.ofDays(7))));
        campaignRepository.save(new Campaign(new CampaignName("campaign"), artifactId, condition));
    }
}
