package com.orbit.server.domain.artifact.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** Artifact 폐기 컬럼의 기본값과 DB 제약을 SQL 로 검증한다. (#220) */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class ArtifactRevocationSchemaTest {

    private static final LocalDateTime REVOKED_AT = LocalDateTime.of(2026, 12, 5, 10, 0);
    private static final String REASON = "부팅 후 CAN 통신 오류";

    @Autowired
    private EntityManager em;

    private Long artifactId;

    @BeforeEach
    void setUp() {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.0.0");
        Artifact artifact = new Artifact(
                release, new ArtifactFile("a".repeat(64), 1, release.originPath()), ArtifactSignatureFixture.SIGNATURE);
        em.persist(artifact);
        em.flush();
        artifactId = artifact.getId();
    }

    @Test
    @DisplayName("폐기 컬럼을 넣지 않고 등록한 파일은 사용 가능 상태다 (배포 중 직전 버전 코드의 등록)")
    void defaultsToAvailable() {
        assertThat(revocation()).isEqualTo("AVAILABLE:null:null");
    }

    @Test
    @DisplayName("폐기 상태와 시각·사유를 함께 저장한다")
    void storesRevocation() {
        update("REVOKED", REVOKED_AT, REASON);

        assertThat(revocation()).isEqualTo("REVOKED:" + REVOKED_AT + ":" + REASON);
    }

    @Test
    @DisplayName("폐기 상태인데 시각이나 사유가 없으면 저장하지 않는다")
    void rejectsRevokedWithoutDetails() {
        assertThatThrownBy(() -> update("REVOKED", REVOKED_AT, null)).isInstanceOf(PersistenceException.class);
        assertThatThrownBy(() -> update("REVOKED", null, REASON)).isInstanceOf(PersistenceException.class);
    }

    @Test
    @DisplayName("사용 가능 상태에 폐기 시각이나 사유가 남으면 저장하지 않는다")
    void rejectsAvailableWithDetails() {
        assertThatThrownBy(() -> update("AVAILABLE", REVOKED_AT, null)).isInstanceOf(PersistenceException.class);
        assertThatThrownBy(() -> update("AVAILABLE", null, REASON)).isInstanceOf(PersistenceException.class);
    }

    @Test
    @DisplayName("정해진 상태 값이 아니면 저장하지 않는다")
    void rejectsUnknownStatus() {
        assertThatThrownBy(() -> update("DELETED", null, null)).isInstanceOf(PersistenceException.class);
    }

    private void update(String status, LocalDateTime revokedAt, String reason) {
        em.createNativeQuery("UPDATE artifact SET status = :status, revoked_at = :revokedAt, revoke_reason = :reason"
                        + " WHERE id = :id")
                .setParameter("status", status)
                .setParameter("revokedAt", revokedAt)
                .setParameter("reason", reason)
                .setParameter("id", artifactId)
                .executeUpdate();
    }

    private String revocation() {
        Object[] row =
                (Object[]) em.createNativeQuery("SELECT status, revoked_at, revoke_reason FROM artifact WHERE id = :id")
                        .setParameter("id", artifactId)
                        .getSingleResult();
        return row[0] + ":" + row[1] + ":" + row[2];
    }
}
