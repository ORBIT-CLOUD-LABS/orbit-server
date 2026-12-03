package com.orbit.server.domain.campaign.dto.command;

import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.TargetRelease;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.global.error.InvalidValueException;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;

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
     * @return 대상 차종·HW 버전·지역·생산 공장. 카나리 첫 단계의 대상 수를 셀 때 쓴다
     * @throws InvalidValueException 대상 값이 비어 있거나 50자를 넘는 경우
     */
    public CampaignTarget target() {
        return new CampaignTarget(release.model(), hwVersions, regions, factories);
    }

    /**
     * @return 카나리 정책 없이 대상 전체에 배포하는 캠페인. 목표 버전은 파일 버전을 따르므로 담지 않는다
     * @throws IllegalStateException 카나리 정책이 있는 요청인 경우. 정책이 있으면 {@link #toCampaign(StageAudience, Instant)} 를 쓴다
     */
    public Campaign toCampaign() {
        if (rollout != null) {
            throw new IllegalStateException("카나리 정책이 있는 캠페인은 첫 단계 대상 수와 함께 만든다.");
        }
        return new Campaign(name, artifactId, condition());
    }

    /**
     * @param firstStageAudience 첫 단계의 경계를 계산할 대상 수
     * @param registeredAt 등록 시각. 카나리 첫 단계의 시작 시각을 정하는 데 쓴다
     * @return 카나리 정책을 따라 첫 단계부터 배포하는 캠페인
     * @throws IllegalStateException 카나리 정책이 없는 요청인 경우. 정책이 없으면 {@link #toCampaign()} 을 쓴다
     * @throws InvalidValueException 카나리 우선 지역·공장이 대상 밖에 있는 경우
     */
    public Campaign toCampaign(StageAudience firstStageAudience, Instant registeredAt) {
        if (rollout == null) {
            throw new IllegalStateException("카나리 정책이 없는 캠페인은 대상 수 없이 만든다.");
        }
        return new Campaign(name, artifactId, condition(), rollout, firstStageAudience, registeredAt);
    }

    private CampaignCondition condition() {
        return new CampaignCondition(target(), currentVersionRange, period);
    }
}
