package com.orbit.server.domain.campaign.service;

import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import com.orbit.server.domain.artifact.service.ArtifactQueryService;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.TargetCampaign;
import com.orbit.server.domain.campaign.domain.TargetVehicle;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.domain.shared.DottedVersion;
import com.orbit.server.global.error.BusinessException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 차량이 업데이트할 캠페인을 고른다. 다른 컨텍스트(체크인, 매니페스트 발급, 진행 현황)는 캠페인을 직접 읽지 않고 이 서비스로만 대상 여부를 묻는다.
 *
 * <p>다른 컨텍스트인 Artifact 는 {@link ArtifactQueryService} 로만 읽는다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CampaignTargetingService {

    private static final String TARGET_VERSION_NAME = "목표 버전";

    private final CampaignRepository campaignRepository;
    private final ArtifactQueryService artifactQueryService;

    /**
     * 차종으로 좁힌 활성 캠페인 중 조건을 모두 만족하고 차량의 현재 버전보다 높은 버전을 배포하는 캠페인을 고른다. 여러 개면 목표 버전이
     * 가장 높은 것, 같으면 나중에 등록한 것을 고른다.
     *
     * <p>카나리 캠페인은 차량이 현재 단계에 포함될 때만 후보가 된다. 포함되지 않으면 같은 차량에 걸린 다른 캠페인이 대상이 될 수 있다.
     *
     * @param criteria 판정할 차량
     * @param now 판정 시각
     * @return 대상 캠페인 ID. 대상이 아니면 빈 값
     */
    // 대상 컬렉션을 지연 로딩하므로 조회부터 판정까지 한 트랜잭션으로 묶는다.
    // 단계 판정은 저장해 둔 경계와 해시만 비교해 집계 쿼리를 더하지 않는다. 우선 선정 방식만 우선 값 컬렉션을 한 번에 읽는다 (#155, #190)
    public Optional<Long> findTargetCampaignId(TargetVehicleCriteria criteria, Instant now) {
        TargetVehicle vehicle = criteria.toTargetVehicle();
        List<Campaign> matched = campaignRepository.findAllActiveByModel(vehicle.model()).stream()
                .filter(campaign -> campaign.targets(vehicle, now))
                .filter(campaign -> campaign.includesAtCurrentStage(criteria.externalId(), vehicle))
                .toList();
        Map<Long, String> targetVersions = targetVersionsOf(matched);
        return matched.stream()
                .map(campaign -> toTargetCampaign(campaign, targetVersions.get(campaign.getArtifactId())))
                .filter(target -> target.upgrades(vehicle.currentVersion()))
                .max(TargetCampaign.PRIORITY)
                .map(TargetCampaign::campaignId);
    }

    /**
     * 캠페인이 있는지 확인한다. 차량이 보고한 업데이트 결과를 기록하기 전에 쓴다.
     *
     * <p>배포를 중지한 비활성 캠페인도 이미 진행 중이던 차량의 결과는 남겨야 하므로 활성 여부는 보지 않는다.
     *
     * @param campaignId 캠페인 ID
     * @return 캠페인이 있으면 true
     */
    public boolean exists(Long campaignId) {
        return campaignRepository.existsById(campaignId);
    }

    /**
     * 요청한 캠페인이 지금 이 차량의 대상인지 다시 확인하고 배포할 파일을 돌려준다. 체크인과 같은 규칙으로 판정하되, 더 높은 버전의
     * 캠페인이 있어도 요청한 캠페인만 본다.
     *
     * <p>판정 순서는 캠페인 없음 → 비활성·기간 밖 → 일시 중지 → 대상 아님이다.
     *
     * @param campaignId 차량이 요청한 캠페인 ID
     * @param criteria 판정할 차량. 현재 버전은 마지막 체크인 때 기록한 값
     * @param now 판정 시각
     * @return 캠페인이 배포하는 파일
     * @throws BusinessException 캠페인이 없으면 CAMPAIGN_NOT_FOUND, 비활성이거나 적용 기간 밖이면 CAMPAIGN_INACTIVE, 적용 기간
     *     안에서 일시 중지했으면 CAMPAIGN_PAUSED, 대상 조건이 맞지 않거나 카나리 현재 단계에 포함되지 않거나 현재 버전이 목표 버전
     *     이상이면 NOT_UPDATE_TARGET
     */
    public ArtifactSummary getTargetArtifact(Long campaignId, TargetVehicleCriteria criteria, Instant now) {
        TargetVehicle vehicle = criteria.toTargetVehicle();
        Campaign campaign = getActiveCampaign(campaignId, now);
        // 단계 밖 차량도 대상 조건이 안 맞는 차량과 같게 거부한다. 차량은 이 응답을 받으면 체크인으로 돌아간다
        if (!campaign.targets(vehicle, now) || !campaign.includesAtCurrentStage(criteria.externalId(), vehicle)) {
            throw new BusinessException(CampaignErrorCode.NOT_UPDATE_TARGET);
        }
        ArtifactSummary artifact = artifactQueryService.getById(campaign.getArtifactId());
        // 체크인과 같게, 현재 버전이 목표 버전 이상이면 배포하지 않는다
        if (!toTargetCampaign(campaign, artifact.version()).upgrades(vehicle.currentVersion())) {
            throw new BusinessException(CampaignErrorCode.NOT_UPDATE_TARGET);
        }
        return artifact;
    }

    /**
     * 결과를 아직 보고하지 않은 후보 차량 중 이 캠페인으로 업데이트할 차량 수를 센다. 진행 현황의 진행 중 차량 수다.
     *
     * <p>대상 조건(대상 차량·현재 버전 범위)에 맞고 현재 버전이 목표 버전보다 낮은 차량을 센다. 활성 여부·적용 기간은 보지 않아, 배포를
     * 중지했거나 기간이 끝난 캠페인에서도 끝내지 못한 차량이 드러나게 한다. 카나리 단계는 아직 보지 않는다. 단계별 현황은 #192 에서
     * 더한다.
     *
     * @param campaignId 캠페인 ID
     * @param candidates 이 캠페인에 결과를 보고하지 않은 차량. 결과를 보고한 차량은 호출하는 쪽이 뺀다
     * @return 진행 중 차량 수
     * @throws BusinessException 캠페인이 없으면 CAMPAIGN_NOT_FOUND
     */
    public long countPendingTargets(Long campaignId, List<TargetVehicleCriteria> candidates) {
        Campaign campaign = getCampaign(campaignId);
        String targetVersion =
                artifactQueryService.getById(campaign.getArtifactId()).version();
        return countPending(campaign, toTargetCampaign(campaign, targetVersion), candidates);
    }

    private long countPending(Campaign campaign, TargetCampaign target, List<TargetVehicleCriteria> candidates) {
        return candidates.stream()
                .map(TargetVehicleCriteria::toTargetVehicle)
                .filter(campaign::includes)
                .filter(vehicle -> target.upgrades(vehicle.currentVersion()))
                .count();
    }

    private Campaign getCampaign(Long campaignId) {
        return campaignRepository
                .findWithTargetById(campaignId)
                .orElseThrow(() -> new BusinessException(CampaignErrorCode.CAMPAIGN_NOT_FOUND));
    }

    private Campaign getActiveCampaign(Long campaignId, Instant now) {
        Campaign campaign = getCampaign(campaignId);
        if (campaign.isActiveAt(now)) {
            return campaign;
        }
        throw new BusinessException(
                campaign.isPausedAt(now) ? CampaignErrorCode.CAMPAIGN_PAUSED : CampaignErrorCode.CAMPAIGN_INACTIVE);
    }

    // 캠페인마다 따로 읽지 않도록 한 번에 읽는다. campaign.artifact_id 는 외래 키라 Artifact 가 빠지는 일은 없다
    private Map<Long, String> targetVersionsOf(List<Campaign> campaigns) {
        // 대상 조건에 맞는 캠페인이 없는 차량은 Artifact 를 읽지 않고 끝낸다
        if (campaigns.isEmpty()) {
            return Map.of();
        }
        Set<Long> artifactIds = campaigns.stream().map(Campaign::getArtifactId).collect(Collectors.toSet());
        return artifactQueryService.findAllByIds(artifactIds).stream()
                .collect(Collectors.toMap(ArtifactSummary::artifactId, ArtifactSummary::version));
    }

    private TargetCampaign toTargetCampaign(Campaign campaign, String targetVersion) {
        return new TargetCampaign(campaign.getId(), DottedVersion.of(targetVersion, TARGET_VERSION_NAME));
    }
}
