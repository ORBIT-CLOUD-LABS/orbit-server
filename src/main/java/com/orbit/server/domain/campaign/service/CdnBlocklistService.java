package com.orbit.server.domain.campaign.service;

import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import com.orbit.server.domain.artifact.service.ArtifactQueryService;
import com.orbit.server.domain.campaign.dto.result.CdnBlocklist;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CDN Edge 가 다운로드를 막을 파일 경로 목록을 만든다. Edge Pod 가 5초마다 부른다. (#209, flow.md "Edge 다운로드 차단과 퍼지")
 *
 * <p>활성 캠페인이 하나도 쓰지 않는 파일을 막는다. 일시 중지·비활성 캠페인만 쓰는 파일과 아직 캠페인이 없는 파일이 들어가고, 같은 파일을
 * 쓰는 활성 캠페인이 하나라도 있으면 빠진다. 파일은 Artifact 에 있으므로 다른 컨텍스트인 Artifact 를 {@link ArtifactQueryService} 로
 * 읽는다. 파일은 차종×버전 수만큼만 쌓여 전체를 읽어 메모리에서 거른다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CdnBlocklistService {

    private static final long NO_VERSION = 0L;

    private final CampaignRepository campaignRepository;
    private final ArtifactQueryService artifactQueryService;

    /**
     * @return 차단 경로와 목록 version
     */
    // 파일, 활성 캠페인, 변경 시각을 나눠 읽으므로 같은 스냅샷에서 읽도록 한 트랜잭션으로 묶는다
    public CdnBlocklist getBlocklist() {
        List<ArtifactSummary> artifacts = artifactQueryService.findAll();
        Set<Long> activeArtifactIds = new HashSet<>(campaignRepository.findActiveArtifactIds());
        List<String> blockedPaths = artifacts.stream()
                .filter(artifact -> !activeArtifactIds.contains(artifact.artifactId()))
                .map(ArtifactSummary::path)
                .toList();
        CdnBlocklist blocklist = new CdnBlocklist(versionOf(artifacts), blockedPaths);
        // Edge Pod 수에 비례해 5초마다 불리므로 DEBUG 로만 남긴다. Edge 로그의 version 과 맞춰 같은 목록을 받았는지 본다
        log.debug(
                "CDN 차단 목록을 만들었습니다: version={}, 차단 경로={}건",
                blocklist.version(),
                blocklist.blockedPaths().size());
        return blocklist;
    }

    // 차단 목록은 파일 등록과 캠페인 등록·상태 변경으로만 바뀌므로 그 시각들 중 가장 늦은 시각을 version 으로 쓴다.
    // 시계가 어긋나면 바뀐 목록의 version 이 오르지 않을 수 있지만(CampaignRepository.findLatestChangedAt),
    // version 은 Edge 로그에서 Pod 끼리 같은 목록인지 보는 용도라 Edge 의 차단 동작에는 영향이 없다
    private long versionOf(List<ArtifactSummary> artifacts) {
        Optional<Instant> latestArtifact =
                artifacts.stream().map(ArtifactSummary::createdAt).max(Instant::compareTo);
        return Stream.of(latestArtifact, campaignRepository.findLatestChangedAt())
                .flatMap(Optional::stream)
                .max(Instant::compareTo)
                .map(Instant::toEpochMilli)
                .orElse(NO_VERSION);
    }
}
