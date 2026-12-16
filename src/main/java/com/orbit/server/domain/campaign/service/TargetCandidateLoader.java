package com.orbit.server.domain.campaign.service;

import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import com.orbit.server.domain.artifact.service.ArtifactQueryService;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.TargetCampaign;
import com.orbit.server.domain.campaign.domain.TargetCandidate;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 차종의 체크인 대상 후보를 DB 에서 읽는다. {@link TargetCandidateCache} 가 처음 채울 때와 보관 시간이 지나 갱신할 때 쓴다. (#273)
 *
 * <p>갱신은 체크인 요청이 아닌 별도 스레드에서 돌아 체크인 트랜잭션에 묶이지 않도록 스스로 트랜잭션을 연다. 처음 채울 때는 요청 스레드에서
 * 돌아 체크인 트랜잭션에 참여한다.
 *
 * <p>다른 컨텍스트인 Artifact 는 {@link ArtifactQueryService} 로만 읽는다.
 */
@Component
@RequiredArgsConstructor
class TargetCandidateLoader {

    private final CampaignRepository campaignRepository;
    private final ArtifactQueryService artifactQueryService;

    /**
     * 차종의 활성 캠페인을 대상 컬렉션까지 모두 읽어 엔티티와 끊긴 후보로 바꾼다. 폐기한 파일을 배포하는 캠페인은 뺀다. (#220)
     *
     * @param model 차종
     * @return 차종의 후보. 활성 캠페인이 없으면 빈 목록
     */
    // 대상 컬렉션과 우선 값 컬렉션은 @BatchSize 로 캠페인 수와 상관없이 컬렉션마다 한 번에 읽는다 (#155)
    @Transactional(readOnly = true)
    public List<TargetCandidate> load(String model) {
        List<Campaign> campaigns = campaignRepository.findAllActiveByModel(model);
        Map<Long, String> targetVersions = deployableTargetVersionsOf(campaigns);
        return campaigns.stream()
                .filter(campaign -> targetVersions.containsKey(campaign.getArtifactId()))
                .map(campaign -> new TargetCandidate(
                        campaign.targetingRule(),
                        TargetCampaign.of(campaign.getId(), targetVersions.get(campaign.getArtifactId()))))
                .toList();
    }

    // 캠페인마다 따로 읽지 않도록 한 번에 읽는다. campaign.artifact_id 는 외래 키라 Artifact 가 빠지는 일은 없고,
    // 폐기한 파일만 빠진다 (#220). 폐기하면 캠페인도 비활성이 되지만, 그 처리가 끝나기 전이나 실패했을 때도 배포하지 않기 위해 여기서도 거른다
    private Map<Long, String> deployableTargetVersionsOf(List<Campaign> campaigns) {
        // 활성 캠페인이 없는 차종은 Artifact 를 읽지 않고 끝낸다
        if (campaigns.isEmpty()) {
            return Map.of();
        }
        Set<Long> artifactIds = campaigns.stream().map(Campaign::getArtifactId).collect(Collectors.toSet());
        return artifactQueryService.findAllByIds(artifactIds).stream()
                .filter(artifact -> !artifact.revoked())
                .collect(Collectors.toMap(ArtifactSummary::artifactId, ArtifactSummary::version));
    }
}
