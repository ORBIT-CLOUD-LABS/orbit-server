package com.orbit.server.domain.campaign.dto.command;

import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.TargetRelease;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutSelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.global.error.InvalidValueException;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * 캠페인 등록 요청.
 *
 * @param name 캠페인 이름
 * @param artifactId 배포할 Artifact ID
 * @param release 대상 차종과 목표 버전. 고른 파일과 같은지 검증한다
 * @param hwVersions 대상 HW 버전. null 이거나 비어 있으면 전체
 * @param regions 대상 지역. null 이거나 비어 있으면 전체
 * @param factories 대상 생산 공장. null 이거나 비어 있으면 전체
 * @param currentVersionRange 대상 차량의 현재 버전 범위
 * @param period 적용 기간
 * @param rollout 카나리 정책. null 이면 대상 전체에 한 번에 배포한다
 */
public record RegisterCampaignCommand(
        CampaignName name,
        Long artifactId,
        TargetRelease release,
        Set<String> hwVersions,
        Set<String> regions,
        Set<String> factories,
        VersionRange currentVersionRange,
        CampaignPeriod period,
        RolloutPolicy rollout) {

    public RegisterCampaignCommand {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(artifactId, "artifactId");
        Objects.requireNonNull(release, "release");
    }

    /**
     * @param countFirstStageAudience 카나리 첫 단계의 대상 수를 센다. 대상 조건과 선정기를 받는다. 카나리 정책이 있을 때만 부른다
     * @param registeredAt 등록 시각. 카나리 첫 단계의 시작 시각을 정하는 데 쓴다
     * @return 등록 즉시 활성 상태인 캠페인. 목표 버전은 파일 버전을 따르므로 담지 않는다
     * @throws InvalidValueException 카나리 우선 지역·공장이 대상 밖에 있는 경우
     */
    // 대상 수를 세는 것은 다른 컨텍스트(Vehicle)를 읽는 서비스의 일이라, 정책 유무 판단만 여기서 하고 세는 방법은 받는다
    public Campaign toCampaign(
            BiFunction<CampaignTarget, RolloutSelector, StageAudience> countFirstStageAudience, Instant registeredAt) {
        CampaignTarget target = new CampaignTarget(release.model(), hwVersions, regions, factories);
        CampaignCondition condition = new CampaignCondition(target, currentVersionRange, period);
        if (rollout == null) {
            return new Campaign(name, artifactId, condition);
        }
        StageAudience audience = countFirstStageAudience.apply(target, rollout.selector());
        return new Campaign(name, artifactId, condition, rollout, audience, registeredAt);
    }
}
