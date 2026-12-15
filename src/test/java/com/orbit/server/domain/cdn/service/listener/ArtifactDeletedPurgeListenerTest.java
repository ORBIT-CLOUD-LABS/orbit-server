package com.orbit.server.domain.cdn.service.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willThrow;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFixture;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.domain.artifact.service.ArtifactDeletionService;
import com.orbit.server.domain.artifact.service.OriginStorage;
import com.orbit.server.domain.cdn.domain.CdnPurge;
import com.orbit.server.domain.cdn.repository.CdnPurgeRepository;
import com.orbit.server.domain.cdn.service.CdnPurgeService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 파일 삭제와 퍼지 기록이 함께 커밋되고 함께 롤백되는지 실제 커밋으로 확인한다. (#269) */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
// 커밋 뒤 상태를 확인하느라 트랜잭션 롤백에 기대지 않으므로 지운다
@Sql(
        statements = {"DELETE FROM cdn_purge", "DELETE FROM artifact"},
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class ArtifactDeletedPurgeListenerTest {

    @MockitoBean
    private OriginStorage originStorage;

    @MockitoSpyBean
    private CdnPurgeService cdnPurgeService;

    @Autowired
    private ArtifactDeletionService artifactDeletionService;

    @Autowired
    private ArtifactRepository artifactRepository;

    @Autowired
    private CdnPurgeRepository cdnPurgeRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("#269: 파일을 삭제하면 그 경로의 퍼지를 기록한다")
    void requestsPurgeWhenDeleted() {
        Artifact artifact = save();

        artifactDeletionService.delete(artifact.getId());

        assertThat(cdnPurgeRepository.findAll()).extracting(CdnPurge::getPath).containsExactly(path(artifact));
    }

    @Test
    @DisplayName("#269: 파일 삭제가 롤백되면 퍼지를 기록하지 않는다")
    void skipsPurgeWhenDeletionRolledBack() {
        Artifact artifact = save();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            artifactDeletionService.delete(artifact.getId());
            status.setRollbackOnly();
        });

        assertThat(cdnPurgeRepository.findAll()).isEmpty();
    }

    // 퍼지 없이 삭제만 되면 다시 등록한 파일 대신 Edge 에 남은 옛 캐시가 내려간다
    @Test
    @DisplayName("#269: 퍼지를 기록하지 못하면 파일 삭제도 되돌린다")
    void rollsBackDeletionWhenPurgeFails() {
        Artifact artifact = save();
        willThrow(new IllegalStateException("퍼지 기록 실패")).given(cdnPurgeService).request(any());

        assertThatThrownBy(() -> artifactDeletionService.delete(artifact.getId()))
                .isInstanceOf(IllegalStateException.class);

        assertThat(artifactRepository.findById(artifact.getId())).isPresent();
    }

    private Artifact save() {
        return artifactRepository.save(ArtifactFixture.of("model-a", "1.0.0"));
    }

    private static String path(Artifact artifact) {
        return artifact.getFile().path();
    }
}
