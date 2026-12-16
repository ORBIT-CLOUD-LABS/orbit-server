package com.orbit.server.domain.campaign.service;

import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import com.orbit.server.domain.artifact.service.ArtifactQueryService;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.TargetCampaign;
import com.orbit.server.domain.campaign.domain.TargetCandidate;
import com.orbit.server.domain.campaign.domain.TargetVehicle;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionProgress;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStageTally;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.campaign.dto.command.ReportedVehicleCommand;
import com.orbit.server.domain.campaign.dto.command.TargetVehicleCommand;
import com.orbit.server.domain.campaign.dto.result.CampaignRolloutProgress;
import com.orbit.server.domain.campaign.dto.result.StageProgress;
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
import java.util.stream.IntStream;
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
    private final RolloutAudienceCounter rolloutAudienceCounter;
    private final RolloutResultCounter rolloutResultCounter;
    private final TargetCandidateCache targetCandidateCache;

    /**
     * 차종으로 좁힌 활성 캠페인 중 조건을 모두 만족하고 차량의 현재 버전보다 높은 버전을 배포하는 캠페인을 고른다. 여러 개면 목표 버전이
     * 가장 높은 것, 같으면 나중에 등록한 것을 고른다.
     *
     * <p>카나리 캠페인은 차량이 현재 단계에 포함될 때만 후보가 된다. 포함되지 않으면 같은 차량에 걸린 다른 캠페인이 대상이 될 수 있다.
     * 폐기한 파일을 배포하는 캠페인은 후보에서 뺀다. (#220)
     *
     * <p>캠페인 등록·상태 변경·단계 승격·파일 폐기는 최대 캐시 보관 시간({@code orbit.campaign.targeting-cache.ttl})만큼 늦게
     * 반영된다. 매니페스트는 {@link #getTargetArtifact} 가 DB 에서 다시 확인한다. (#273)
     *
     * @param command 판정할 차량
     * @param now 판정 시각
     * @return 대상 캠페인 ID. 대상이 아니면 빈 값
     */
    // 후보는 차종별로 잠깐 캐시하고, 적용 기간처럼 시각이 들어가는 판정은 캐시한 값에 대해 매번 now 로 다시 한다 (#273).
    // 단계 판정은 저장해 둔 경계와 해시만 비교해 집계 쿼리를 더하지 않는다 (#190)
    public Optional<Long> findTargetCampaignId(TargetVehicleCommand command, Instant now) {
        TargetVehicle vehicle = command.toTargetVehicle();
        return targetCandidateCache.get(vehicle.attributes().model(), this::findCandidates).stream()
                .filter(candidate -> candidate.targets(command.externalId(), vehicle, now))
                .map(TargetCandidate::target)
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
     * <p>판정 순서는 캠페인 없음 → 비활성·기간 밖 → 일시 중지 → 대상 조건·카나리 단계 → 파일 폐기 → 목표 버전이다. 파일은 대상
     * 조건을 통과한 차량만 읽는다.
     *
     * @param campaignId 차량이 요청한 캠페인 ID
     * @param command 판정할 차량. 현재 버전은 마지막 체크인 때 기록한 값
     * @param now 판정 시각
     * @return 캠페인이 배포하는 파일
     * @throws BusinessException 캠페인이 없으면 CAMPAIGN_NOT_FOUND, 비활성이거나 적용 기간 밖이거나 배포할 파일을 폐기했으면
     *     CAMPAIGN_INACTIVE, 적용 기간 안에서 일시 중지했으면 CAMPAIGN_PAUSED, 대상 조건이 맞지 않거나 카나리 현재 단계에 포함되지
     *     않거나 현재 버전이 목표 버전 이상이면 NOT_UPDATE_TARGET
     */
    public ArtifactSummary getTargetArtifact(Long campaignId, TargetVehicleCommand command, Instant now) {
        TargetVehicle vehicle = command.toTargetVehicle();
        Campaign campaign = getActiveCampaign(campaignId, now);
        // 단계 밖 차량도 대상 조건이 안 맞는 차량과 같게 거부한다. 차량은 이 응답을 받으면 체크인으로 돌아간다
        if (!campaign.targetingRule().admits(command.externalId(), vehicle, now)) {
            throw new BusinessException(CampaignErrorCode.NOT_UPDATE_TARGET);
        }
        ArtifactSummary artifact = artifactQueryService.getById(campaign.getArtifactId());
        // 폐기한 파일의 캠페인은 곧 비활성이 되므로 비활성과 같게 거부한다 (#220).
        // 차량은 CAMPAIGN_INACTIVE 를 대상 아님으로 처리하지만, 모르는 오류 코드는 재시도할 오류로 보므로 새 코드를 두지 않는다
        if (artifact.revoked()) {
            throw new BusinessException(CampaignErrorCode.CAMPAIGN_INACTIVE);
        }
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
     * 중지했거나 기간이 끝난 캠페인에서도 끝내지 못한 차량이 드러나게 한다. 카나리 단계는 보지 않아 아직 단계에 포함되지 않은 차량도
     * 센다. 카나리 캠페인은 {@link #getRolloutProgress} 의 단계별 진행 중 수와 대기를 더한 값이 이 값과 같다.
     *
     * @param campaignId 캠페인 ID
     * @param candidates 이 캠페인에 결과를 보고하지 않은 차량. 결과를 보고한 차량은 호출하는 쪽이 뺀다
     * @return 진행 중 차량 수
     * @throws BusinessException 캠페인이 없으면 CAMPAIGN_NOT_FOUND
     */
    public long countPendingTargets(Long campaignId, List<TargetVehicleCommand> candidates) {
        return pendingTargets(getCampaign(campaignId), candidates).size();
    }

    /**
     * 카나리 캠페인의 진행 현황을 단계별로 나눈다. 진행 현황 API 와 자동 승격·자동 중단(#193)이 같은 기준을 쓰도록 이 메서드로 묻는다.
     * (#192)
     *
     * <p>차량은 처음 포함된 단계에만 센다. 결과를 보고한 차량은 대상 조건과 상관없이 단계만 보고, 결과를 보고하지 않은 차량은
     * {@link #countPendingTargets} 와 같은 기준으로 진행 중인 차량만 센다. 결과를 보고했지만 지금은 현재 단계에도 포함되지 않는 차량
     * (재등록으로 우선 그룹을 벗어난 차량)은 어느 단계에도 세지 않는다.
     *
     * @param campaignId 캠페인 ID
     * @param reported 이 캠페인에 결과를 보고한 차량
     * @param unreported 이 캠페인에 결과를 보고하지 않은 차량
     * @param now 자동 승격 대기 시간을 잴 시각
     * @return 단계별 진행 현황. 카나리 정책이 없는 캠페인이면 빈 값
     * @throws BusinessException 캠페인이 없으면 CAMPAIGN_NOT_FOUND
     */
    // 결과 보고를 단계별로 세는 부분은 자동 판정(#193)과 같이 쓰는 RolloutResultCounter 에 있다. 체크인 경로가 아니라 집계 쿼리를 더해도 된다
    public Optional<CampaignRolloutProgress> getRolloutProgress(
            Long campaignId,
            List<ReportedVehicleCommand> reported,
            List<TargetVehicleCommand> unreported,
            Instant now) {
        Campaign campaign = getCampaign(campaignId);
        return campaign.getRollout().map(rollout -> rolloutProgressOf(campaign, rollout, reported, unreported, now));
    }

    private CampaignRolloutProgress rolloutProgressOf(
            Campaign campaign,
            CampaignRollout rollout,
            List<ReportedVehicleCommand> reported,
            List<TargetVehicleCommand> unreported,
            Instant now) {
        StageAudience audience = rolloutAudienceCounter.count(
                campaign.getCondition().getTarget(), rollout.getPolicy().selector());
        RolloutStageTally tally = rolloutResultCounter.count(campaign, rollout, audience, reported);
        pendingTargets(campaign, unreported)
                .forEach(vehicle -> tally.addPending(
                        campaign.rolloutBucketOf(vehicle.externalId()),
                        vehicle.attributes().region(),
                        vehicle.attributes().factory()));
        List<StageProgress> stages = IntStream.rangeClosed(1, tally.stageCount())
                .mapToObj(stage -> StageProgress.of(
                        stage,
                        rollout.getPolicy().cumulativePercentAt(stage),
                        tally.resultsAt(stage),
                        tally.inProgressAt(stage)))
                .toList();
        AutoPromotionProgress autoPromotion = rollout.autoPromotionProgress(tally.resultsAt(tally.stageCount()), now)
                .orElse(null);
        return CampaignRolloutProgress.of(campaign, rollout, stages, tally.waiting(), autoPromotion);
    }

    // 진행 중 기준은 전체 진행 중 수와 단계별 진행 중 수가 이 한 곳을 같이 쓴다
    private List<TargetVehicleCommand> pendingTargets(Campaign campaign, List<TargetVehicleCommand> candidates) {
        TargetCampaign target = toTargetCampaign(
                campaign, artifactQueryService.getById(campaign.getArtifactId()).version());
        return candidates.stream()
                .filter(command -> awaitsUpdate(campaign, target, command.toTargetVehicle()))
                .toList();
    }

    // 진행 중 = 대상 조건에 맞고 아직 목표 버전보다 낮은 차량
    private static boolean awaitsUpdate(Campaign campaign, TargetCampaign target, TargetVehicle vehicle) {
        return campaign.includes(vehicle) && target.upgrades(vehicle.currentVersion());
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

    // 차종의 활성 캠페인을 대상 컬렉션까지 모두 읽어 엔티티와 끊긴 후보로 바꾼다.
    // 대상 컬렉션과 우선 값 컬렉션은 @BatchSize 로 캠페인 수와 상관없이 컬렉션마다 한 번에 읽는다 (#155)
    private List<TargetCandidate> findCandidates(String model) {
        List<Campaign> campaigns = campaignRepository.findAllActiveByModel(model);
        Map<Long, String> targetVersions = deployableTargetVersionsOf(campaigns);
        return campaigns.stream()
                .filter(campaign -> targetVersions.containsKey(campaign.getArtifactId()))
                .map(campaign -> new TargetCandidate(
                        campaign.targetingRule(),
                        toTargetCampaign(campaign, targetVersions.get(campaign.getArtifactId()))))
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

    private TargetCampaign toTargetCampaign(Campaign campaign, String targetVersion) {
        return new TargetCampaign(campaign.getId(), DottedVersion.of(targetVersion, TARGET_VERSION_NAME));
    }
}
