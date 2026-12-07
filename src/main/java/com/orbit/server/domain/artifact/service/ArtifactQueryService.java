package com.orbit.server.domain.artifact.service;

import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import com.orbit.server.domain.artifact.exception.ArtifactErrorCode;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.global.error.BusinessException;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 캠페인 등록 때 고를 수 있도록 등록한 Origin 파일을 조회한다. (ORIGIN-REQ-001, CAMPAIGN-REQ-001)
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ArtifactQueryService {

    private final ArtifactRepository artifactRepository;

    /**
     * 차종이 있으면 그 차종의 파일만, 없으면 전체 파일을 조회한다.
     *
     * @param model 차종. 선택이며, null 이거나 공백이면 필터링하지 않는다
     * @return 최근 등록한 순서의 Origin 파일. 없으면 빈 목록
     */
    public List<ArtifactSummary> findAll(String model) {
        // ?model= 처럼 값 없이 온 필터는 필터가 없는 것으로 본다
        if (!StringUtils.hasText(model)) {
            return findAll();
        }
        return artifactRepository.findSummariesByModel(model);
    }

    /**
     * 전체 파일을 조회한다. 캠페인 컨텍스트가 CDN Edge 다운로드 차단 목록(#209)을 만들 때 쓴다.
     *
     * @return 최근 등록한 순서의 Origin 파일. 없으면 빈 목록
     */
    public List<ArtifactSummary> findAll() {
        return artifactRepository.findAllSummaries();
    }

    /**
     * 파일 한 건을 조회한다. 관리자의 상세 조회와 캠페인 등록에서 쓴다. 캠페인 컨텍스트는 Artifact 를 직접 읽지 않고 이 메서드로
     * 차종·버전을 확인한다. (CAMPAIGN-REQ-001)
     *
     * @param artifactId Artifact ID
     * @return 이 ID 의 Origin 파일
     * @throws BusinessException 파일이 없으면 ARTIFACT_NOT_FOUND
     */
    public ArtifactSummary getById(Long artifactId) {
        return artifactRepository
                .findSummaryById(artifactId)
                .orElseThrow(() -> new BusinessException(ArtifactErrorCode.ARTIFACT_NOT_FOUND));
    }

    /**
     * 여러 파일을 한 번에 조회한다. 캠페인 컨텍스트가 캠페인 목록에 목표 버전을 채울 때 캠페인마다 따로 조회하지 않도록 쓴다.
     *
     * @param artifactIds Artifact ID. 비어 있으면 빈 목록
     * @return 이 ID 들의 Origin 파일. 순서는 정하지 않으며 없는 ID 는 빠진다
     */
    public List<ArtifactSummary> findAllByIds(Collection<Long> artifactIds) {
        return artifactRepository.findSummariesByIds(artifactIds);
    }

    /**
     * 파일 행을 호출한 쪽 트랜잭션이 끝날 때까지 잠근 뒤, 배포에 쓸 수 있는 파일인지 확인하고 조회한다. 같은 파일로 캠페인을 동시에
     * 등록하는 요청을 순서대로 처리하기 위해 쓴다. (CAMPAIGN-POL-001)
     *
     * <p>폐기도 같은 행을 잠그므로 폐기와 캠페인 등록이 겹쳐도 순서가 정해진다. 폐기가 먼저면 등록이 거부되고, 등록이 먼저면 폐기 뒤
     * 캠페인 컨텍스트가 그 캠페인을 끝낸다. (#220)
     *
     * <p>호출한 쪽 트랜잭션의 첫 조회여야 한다. MySQL(REPEATABLE READ)은 첫 일반 조회 시점에 읽기 기준을 고정하므로, 잠금 전에 다른
     * 조회를 하면 앞선 요청이 커밋한 캠페인을 보지 못한다.
     *
     * @param artifactId Artifact ID
     * @return 이 ID 의 Origin 파일
     * @throws BusinessException 파일이 없으면 ARTIFACT_NOT_FOUND, 폐기했으면 ARTIFACT_REVOKED
     */
    // 트랜잭션 밖에서 부르면 조회가 끝나는 즉시 잠금이 풀려 의미가 없으므로 진행 중인 트랜잭션을 요구한다
    @Transactional(propagation = Propagation.MANDATORY)
    public ArtifactSummary lockAndGetAvailableById(Long artifactId) {
        artifactRepository
                .lockById(artifactId)
                .orElseThrow(() -> new BusinessException(ArtifactErrorCode.ARTIFACT_NOT_FOUND));
        ArtifactSummary artifact = getById(artifactId);
        if (artifact.revoked()) {
            throw new BusinessException(ArtifactErrorCode.ARTIFACT_REVOKED);
        }
        return artifact;
    }
}
