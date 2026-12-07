package com.orbit.server.domain.artifact.domain;

import com.orbit.server.global.error.InvalidValueException;
import com.orbit.server.global.error.Preconditions;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.time.Instant;
import java.util.Objects;

/**
 * 관리자가 Origin 파일을 폐기한 시각과 사유. (#220)
 *
 * @param revokedAt 폐기한 시각. null 불가
 * @param reason 폐기 사유. 공백 불가, 200자 이하
 */
@Embeddable
public record ArtifactRevocation(
        @Column(name = "revoked_at") Instant revokedAt,
        @Column(name = "revoke_reason") String reason) {

    public static final int REASON_MAX_LENGTH = 200;

    /**
     * @throws InvalidValueException 사유가 비어 있거나 200자를 넘는 경우
     */
    public ArtifactRevocation {
        Objects.requireNonNull(revokedAt, "revokedAt");
        Preconditions.requireText(reason, REASON_MAX_LENGTH, "폐기 사유");
    }
}
