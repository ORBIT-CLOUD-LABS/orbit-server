package com.orbit.server.domain.artifact.service;

import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactRevocation;
import com.orbit.server.domain.artifact.domain.event.ArtifactRevoked;
import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import com.orbit.server.domain.artifact.exception.ArtifactErrorCode;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.error.InvalidValueException;
import com.orbit.server.global.logging.LogKeys;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 잘못 배포한 Origin 파일을 폐기해 이후 배포에 쓰지 않게 한다. (#220)
 *
 * <p>캠페인·설치 이력이 파일을 참조하고 원인 분석에도 파일이 필요하므로 지우지 않고 상태만 바꾼다. 이 파일을 배포하던 캠페인은
 * {@link ArtifactRevoked} 를 받은 캠페인 컨텍스트가 끝낸다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ArtifactRevocationService {

    private final ArtifactRepository artifactRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /**
     * 파일을 폐기한다. 이미 폐기했으면 처음 폐기 정보를 그대로 두고, 캠페인 정리를 다시 하도록 이벤트만 다시 발행한다.
     *
     * @param artifactId Artifact ID
     * @param reason 폐기 사유
     * @return 폐기한 파일
     * @throws BusinessException 파일이 없으면 ARTIFACT_NOT_FOUND
     * @throws InvalidValueException 사유가 비어 있거나 200자를 넘는 경우
     */
    // 잠금을 커밋까지 유지하고, 바꾼 상태를 같은 영속성 컨텍스트에서 다시 읽도록 한 트랜잭션으로 묶는다
    @Transactional
    public ArtifactSummary revoke(Long artifactId, String reason) {
        Artifact artifact = artifactRepository
                .findForUpdateById(artifactId)
                .orElseThrow(() -> new BusinessException(ArtifactErrorCode.ARTIFACT_NOT_FOUND));
        // 폐기 사유는 관리자가 적는 운영 메모라 로그에는 남기지 않고 DB 에만 둔다
        if (artifact.revoke(new ArtifactRevocation(clock.instant(), reason))) {
            log.atInfo()
                    .addKeyValue(LogKeys.ARTIFACT_ID, artifactId)
                    .log("Origin 파일을 폐기했습니다: artifactId={}", artifactId);
        }
        eventPublisher.publishEvent(new ArtifactRevoked(artifactId));
        // 조회 쿼리 전에 변경을 내보내므로 바꾼 상태가 응답에 담긴다
        return artifactRepository
                .findSummaryById(artifactId)
                .orElseThrow(() -> new BusinessException(ArtifactErrorCode.ARTIFACT_NOT_FOUND));
    }
}
