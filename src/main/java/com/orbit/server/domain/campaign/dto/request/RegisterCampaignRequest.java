package com.orbit.server.domain.campaign.dto.request;

import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.TargetRelease;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotion;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotionMode;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelection;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelectionMethod;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStages;
import com.orbit.server.domain.campaign.dto.command.RegisterCampaignCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * 캠페인 등록 요청.
 *
 * @param name 캠페인 이름
 * @param artifactId 배포할 Origin 파일 ID
 * @param targetVersion 목표 버전. 고른 파일의 버전과 같아야 한다
 * @param target 대상 차량 조건
 * @param startAt 적용 시작 시각
 * @param endAt 적용 종료 시각. 시작 시각보다 늦어야 한다
 * @param rollout 카나리 정책. 생략하면 대상 전체에 한 번에 배포한다
 */
public record RegisterCampaignRequest(
        @NotBlank String name,
        @NotNull Long artifactId,
        @NotBlank String targetVersion,
        @NotNull @Valid Target target,
        @NotNull Instant startAt,
        @NotNull Instant endAt,
        @Valid Rollout rollout) {

    /**
     * 캠페인 대상 차량 조건.
     *
     * @param model 대상 차종. 고른 파일의 차종과 같아야 한다
     * @param hwVersions 대상 HW 버전. 생략하거나 비어 있으면 전체
     * @param regions 대상 지역. 생략하거나 비어 있으면 전체
     * @param factories 대상 생산 공장. 생략하거나 비어 있으면 전체
     * @param currentVersionMin 대상 차량의 최소 현재 버전(포함). 생략하거나 비어 있으면 제한 없음
     * @param currentVersionMax 대상 차량의 최대 현재 버전(포함). 생략하거나 비어 있으면 제한 없음
     */
    public record Target(
            @NotBlank String model,
            Set<String> hwVersions,
            Set<String> regions,
            Set<String> factories,
            String currentVersionMin,
            String currentVersionMax) {}

    /**
     * 카나리 정책. 값 범위와 조합 규칙은 도메인 값 객체가 검증한다.
     *
     * @param selection 선정 방식
     * @param priorityValues 우선할 지역·공장. 우선 방식이면 필수, 비율 방식이면 생략
     * @param stages 단계별 누적 비율(%). 3~5개, 1~100, 엄격 증가, 마지막 100
     * @param promotion 승격 방식
     * @param autoPromotion 자동 승격 조건. {@code AUTO} 면 필수, {@code MANUAL} 이면 생략
     * @param autoHalt 자동 중단 기준. 생략하면 자동 중단을 쓰지 않는다
     */
    public record Rollout(
            @NotNull RolloutSelectionMethod selection,
            Set<String> priorityValues,
            @NotNull List<Integer> stages,
            @NotNull RolloutPromotionMode promotion,
            @Valid AutoPromotion autoPromotion,
            @Valid AutoHalt autoHalt) {

        RolloutPolicy toPolicy() {
            return new RolloutPolicy(
                    new RolloutSelection(selection, priorityValues),
                    new RolloutStages(stages),
                    new RolloutPromotion(promotion, autoPromotion == null ? null : autoPromotion.toCondition()),
                    autoHalt == null ? null : autoHalt.toCondition());
        }
    }

    /**
     * 자동 승격 조건.
     *
     * @param minSuccessRate 최소 성공률(%). 1~100
     * @param minReportCount 최소 결과 보고 수. 1 이상
     * @param minWaitMinutes 단계 시작 뒤 최소 대기 시간(분). 0 이상
     */
    public record AutoPromotion(
            @NotNull Integer minSuccessRate,
            @NotNull Integer minReportCount,
            @NotNull Integer minWaitMinutes) {

        AutoPromotionCondition toCondition() {
            return new AutoPromotionCondition(minSuccessRate, minReportCount, minWaitMinutes);
        }
    }

    /**
     * 자동 중단 기준.
     *
     * @param maxFailureRate 최대 실패율(%). 0~99. 넘으면 캠페인을 일시 중지한다
     * @param minReportCount 판정에 필요한 최소 결과 보고 수. 1 이상
     */
    public record AutoHalt(
            @NotNull Integer maxFailureRate, @NotNull Integer minReportCount) {

        AutoHaltCondition toCondition() {
            return new AutoHaltCondition(maxFailureRate, minReportCount);
        }
    }

    public RegisterCampaignCommand toCommand() {
        return new RegisterCampaignCommand(
                new CampaignName(name),
                artifactId,
                new TargetRelease(target.model(), targetVersion),
                target.hwVersions(),
                target.regions(),
                target.factories(),
                new VersionRange(target.currentVersionMin(), target.currentVersionMax()),
                new CampaignPeriod(startAt, endAt),
                rollout == null ? null : rollout.toPolicy());
    }
}
