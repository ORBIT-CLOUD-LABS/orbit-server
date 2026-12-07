package com.orbit.server.domain.artifact.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Origin 에 등록한 업데이트 파일.
 *
 * <p>등록한 파일은 수정하지 않는다. 같은 차종의 새 버전은 새 Artifact 로 등록한다. 바뀌는 것은 폐기 상태뿐이다. (#220)
 */
@Entity
@Table(name = "artifact")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Artifact {

    // 저장 전이면 null
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Embedded
    private ArtifactRelease release;

    @Embedded
    private ArtifactFile file;

    @Embedded
    private ArtifactSignature signature;

    // MySQL 방언은 enum 을 네이티브 ENUM 타입으로 매핑하므로 VARCHAR 컬럼에 맞춘다
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status")
    private ArtifactStatus status;

    // 폐기하지 않았으면 null
    @Getter(AccessLevel.NONE)
    @Embedded
    private ArtifactRevocation revocation;

    // 등록 시각은 DB 시각(NOW(3))을 기준으로 한다
    @Generated
    @Column(name = "created_at")
    private Instant createdAt;

    /**
     * 등록 때 검증한 펌웨어 서명과 함께 업데이트 파일을 등록한다. (ORIGIN-POL-001)
     *
     * @param release 차종과 버전. null 불가
     * @param file 파일 해시·크기·Origin 경로. null 불가
     * @param signature 검증을 마친 펌웨어 서명과 키 버전. null 불가
     */
    public Artifact(ArtifactRelease release, ArtifactFile file, ArtifactSignature signature) {
        this.release = Objects.requireNonNull(release, "release");
        this.file = Objects.requireNonNull(file, "file");
        this.signature = Objects.requireNonNull(signature, "signature");
        this.status = ArtifactStatus.AVAILABLE;
    }

    /**
     * 파일을 폐기해 이후 배포에 쓰지 않게 한다. 이미 폐기했으면 처음 폐기한 시각과 사유를 그대로 둔다. 폐기 요청을 재시도해도 결과가
     * 같도록 하기 위해서다. (#220)
     *
     * @param revocation 폐기 시각과 사유. null 불가
     * @return 이번 호출로 폐기했으면 true, 이미 폐기한 파일이면 false
     */
    public boolean revoke(ArtifactRevocation revocation) {
        Objects.requireNonNull(revocation, "revocation");
        if (isRevoked()) {
            return false;
        }
        this.status = ArtifactStatus.REVOKED;
        this.revocation = revocation;
        return true;
    }

    /**
     * @return 폐기했으면 true
     */
    public boolean isRevoked() {
        return status == ArtifactStatus.REVOKED;
    }

    /**
     * @return 폐기 시각과 사유. 폐기하지 않았으면 빈 값
     */
    public Optional<ArtifactRevocation> getRevocation() {
        return Optional.ofNullable(revocation);
    }
}
