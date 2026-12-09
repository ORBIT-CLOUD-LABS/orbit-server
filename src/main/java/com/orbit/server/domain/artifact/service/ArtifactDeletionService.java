package com.orbit.server.domain.artifact.service;

import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.event.ArtifactDeleted;
import com.orbit.server.domain.artifact.exception.ArtifactErrorCode;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.logging.LogKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 캠페인에 쓰이지 않는 Origin 파일을 삭제한다. 잘못 올렸거나 더 이상 두지 않을 파일을 관리자가 정리하는 데 쓴다. (#239)
 *
 * <p>배포에 쓴 파일을 막는 것은 폐기({@link ArtifactRevocationService})다. 캠페인이 참조하는 파일은 캠페인을 먼저 지워야 지울 수 있다.
 * Origin 저장소의 파일은 삭제가 커밋된 뒤 {@link ArtifactDeleted} 를 받아 지운다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ArtifactDeletionService {

    private final ArtifactRepository artifactRepository;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 파일을 삭제한다. 삭제한 뒤 같은 차종·버전을 다시 등록할 수 있다.
     *
     * <p>다시 등록한 파일은 같은 Origin 경로를 쓰고, CDN Edge 는 경로로 캐시하며 삭제할 때 캐시를 비우지 않는다. 그래서 Edge 에 옛 파일이 남아
     * 있는 동안 다른 내용으로 다시 등록해 배포하면 차량이 옛 파일을 받아 해시 검증에 실패할 수 있다. 잘못 올린 파일을 바로잡을 때는 더 높은
     * 버전으로 등록한다.
     *
     * @param artifactId Artifact ID
     * @throws BusinessException 파일이 없으면 ARTIFACT_NOT_FOUND, 캠페인이 참조하면 ARTIFACT_IN_USE
     */
    // 캠페인은 Artifact 를 아는 쪽이라 여기서 캠페인 컨텍스트를 부르면 순환한다. 참조 여부는 campaign.artifact_id FK 가 판정하게 한다.
    // 같은 파일로 캠페인을 등록하는 요청과 같은 행 잠금을 잡아, 등록이 먼저면 FK 에 걸리고 삭제가 먼저면 등록이 파일을 못 찾는다
    @Transactional
    public void delete(Long artifactId) {
        Artifact artifact = artifactRepository
                .findForUpdateById(artifactId)
                .orElseThrow(() -> new BusinessException(ArtifactErrorCode.ARTIFACT_NOT_FOUND));
        artifactRepository.delete(artifact);
        try {
            // FK 위반을 커밋이 아닌 여기서 받아 응답 코드로 바꾸기 위해 바로 내보낸다
            artifactRepository.flush();
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(ArtifactErrorCode.ARTIFACT_IN_USE, e);
        }
        log.atInfo()
                .addKeyValue(LogKeys.ARTIFACT_ID, artifactId)
                .log(
                        "Origin 파일을 삭제했습니다: artifactId={}, path={}",
                        artifactId,
                        artifact.getFile().path());
        eventPublisher.publishEvent(new ArtifactDeleted(artifactId, artifact.getFile()));
    }
}
