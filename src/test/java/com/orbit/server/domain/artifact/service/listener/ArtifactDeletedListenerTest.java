package com.orbit.server.domain.artifact.service.listener;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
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

/**
 * 파일 삭제가 커밋된 뒤에만 Origin 파일을 지우는지 실제 커밋으로 확인한다. (#239)
 *
 * <p>캠페인이 쓰는 파일처럼 삭제가 거부되면 이벤트가 나가지 않는다는 것은 {@code ArtifactDeletionServiceTest} 가 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
// 커밋 뒤 동작을 확인하느라 트랜잭션 롤백에 기대지 않으므로 지운다
@Sql(statements = "DELETE FROM artifact", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class ArtifactDeletedListenerTest {

    @MockitoBean
    private OriginStorage originStorage;

    @Autowired
    private ArtifactDeletionService artifactDeletionService;

    @Autowired
    private ArtifactRepository artifactRepository;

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
}
