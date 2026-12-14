package com.orbit.server.domain.campaign.domain;

import com.orbit.server.domain.campaign.domain.change.CampaignChange;
import com.orbit.server.domain.campaign.domain.change.CampaignChangeAction;
import com.orbit.server.domain.campaign.domain.change.RolloutVerdict;
import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.RolloutJudgement;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotion;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStages;
import com.orbit.server.domain.campaign.domain.rollout.StageResults;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.global.error.InvalidValueException;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 업데이트 파일을 조건에 맞는 차량에 배포하는 캠페인.
 *
 * <p>다른 Aggregate 인 Artifact 는 ID 로만 참조한다. 목표 버전은 Artifact 의 버전을 따르므로 따로 저장하지 않는다.
 */
@Entity
@Table(name = "campaign")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Campaign {

    // 저장 전이면 null
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 목표 버전은 Artifact 에 있으므로 대상 판정에서 이 ID 로 조회한다
    @Column(name = "artifact_id")
    private Long artifactId;

    @Embedded
    private CampaignName name;

    @Embedded
    private CampaignCondition condition;

    // MySQL 방언은 enum 을 네이티브 ENUM 타입으로 매핑하므로 VARCHAR 컬럼에 맞춘다
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status")
    private CampaignStatus status;

    // 카나리 정책이 없는 캠페인이면 null 이거나 Hibernate 가 채운 빈 객체다(CampaignRollout.isEmpty).
    // 둘을 같게 다루도록 Lombok 대신 직접 만든 getRollout() 으로 읽는다
    @Embedded
    private CampaignRollout rollout;

    // 아직 상태를 바꾼 적 없으면 null. Lombok 대신 직접 만든 getLastChange() 로 읽는다
    @Getter(AccessLevel.NONE)
    @Embedded
    private CampaignChange lastChange;

    @Generated
    @Column(name = "created_at")
    private Instant createdAt;

    /**
     * 카나리 정책 없이 대상 차량 전체에 한 번에 배포하는 캠페인을 등록한다. 등록 즉시 활성 상태가 되어 체크인 대상 판정에 반영된다.
     *
     * @param name 캠페인 이름. null 불가
     * @param artifactId 배포할 Artifact ID. null 불가
     * @param condition 대상 차량 조건과 적용 기간. null 불가
     */
    public Campaign(CampaignName name, Long artifactId, CampaignCondition condition) {
        this.name = Objects.requireNonNull(name, "name");
        this.artifactId = Objects.requireNonNull(artifactId, "artifactId");
        this.condition = Objects.requireNonNull(condition, "condition");
        this.status = CampaignStatus.ACTIVE;
    }

    /**
     * 카나리 정책을 따라 단계적으로 배포하는 캠페인을 등록한다. 첫 단계에서 시작한다.
     *
     * <p>적용 기간 시작 전에 등록하면 첫 단계는 기간 시작 시각에 시작한 것으로 본다. 등록 시각부터 재면 기간이 시작되자마자 자동 승격의
     * 최소 대기 시간이 이미 지난 것이 되기 때문이다.
     *
     * @param name 캠페인 이름. null 불가
     * @param artifactId 배포할 Artifact ID. null 불가
     * @param condition 대상 차량 조건과 적용 기간. null 불가
     * @param policy 카나리 정책. null 불가
     * @param firstStageAudience 첫 단계의 경계를 계산할 대상 수. 등록할 때 센다. null 불가
     * @param registeredAt 등록 시각. null 불가
     * @throws InvalidValueException 우선할 지역·공장이 대상 밖에 있는 경우
     */
    public Campaign(
            CampaignName name,
            Long artifactId,
            CampaignCondition condition,
            RolloutPolicy policy,
            StageAudience firstStageAudience,
            Instant registeredAt) {
        this(name, artifactId, condition);
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(registeredAt, "registeredAt");
        CampaignTarget target = condition.getTarget();
        policy.requirePrioritiesWithin(target.getRegions(), target.getFactories());
        Instant startAt = condition.getPeriod().startAt();
        Instant firstStageStartedAt = registeredAt.isAfter(startAt) ? registeredAt : startAt;
        this.rollout = new CampaignRollout(policy, firstStageAudience, firstStageStartedAt);
    }

    /**
     * 차량이 이 캠페인의 대상 조건과 적용 기간을 모두 만족하는지 판정한다. (VEHICLE-POL-001)
     *
     * <p>활성 여부는 호출하는 쪽이 활성 캠페인만 골라 판정한다. 현재 버전이 이미 목표 버전인지는 목표 버전이 Artifact 에 있으므로
     * 여기서 보지 않고, 대상 캠페인을 고르는 쪽에서 거른다.
     *
     * @param vehicle 판정할 차량
     * @param now 판정 시각
     * @return 대상 조건과 적용 기간을 모두 만족하면 true
     */
    public boolean targets(TargetVehicle vehicle, Instant now) {
        return condition.matches(vehicle, now);
    }

    /**
     * 차량이 카나리 현재 단계에 포함되는지 판정한다. 대상 조건은 {@link #targets} 로 따로 본다. (#190)
     *
     * <p>같은 차량은 단계가 바뀌어도 포함 여부가 흔들리지 않고, 한 번 포함되면 이후 단계에서도 포함된다. 다만 우선 선정 방식에서 재등록으로
     * 지역·생산 공장이 바뀌어 우선 그룹을 벗어난 차량은 나머지 차량의 경계로 다시 판정한다. 체크인 경로에 차량별 포함 이력을 두지 않기
     * 때문이다. (#161)
     *
     * @param externalId 차량이 보낸 식별자. 포함 순서를 정하는 해시에 쓴다
     * @param vehicle 판정할 차량. 우선 선정 방식이면 지역·생산 공장으로 우선 그룹을 가린다
     * @return 현재 단계에 포함되거나 카나리 정책이 없는 캠페인이면 true
     */
    public boolean includesAtCurrentStage(String externalId, TargetVehicle vehicle) {
        return getRollout()
                .map(rollout -> rollout.includes(
                        rolloutBucketOf(externalId),
                        vehicle.attributes().region(),
                        vehicle.attributes().factory()))
                .orElse(true);
    }

    /**
     * 이 캠페인에서 차량의 카나리 버킷을 계산한다. 체크인 판정과 단계별 집계(#192)가 같은 버킷을 쓴다.
     *
     * @param externalId 저장된 차량 식별자. 체크인 판정과 같은 버킷이 나오도록 DB 값을 넘긴다
     * @return 차량의 버킷
     */
    public RolloutBucket rolloutBucketOf(String externalId) {
        return RolloutBucket.of(id, externalId);
    }

    /**
     * 차량이 이 캠페인의 대상 조건을 만족하는지 활성 여부·적용 기간과 상관없이 판정한다.
     *
     * <p>진행 현황은 배포를 중지했거나 기간이 끝난 캠페인에서도 아직 끝내지 못한 차량을 보여 줘야 하므로 기간을 보지 않는다.
     *
     * @param vehicle 판정할 차량
     * @return 대상 조건을 만족하면 true
     */
    public boolean includes(TargetVehicle vehicle) {
        return condition.includes(vehicle);
    }

    /**
     * 지금 배포 중인 캠페인인지 판정한다. 매니페스트를 발급하기 전에 요청한 캠페인이 비활성이거나 기간 밖인지 확인하는 데 쓴다.
     * (MANIFEST-POL-001)
     *
     * @param now 판정 시각
     * @return 활성 상태이고 적용 기간 안이면 true
     */
    public boolean isActiveAt(Instant now) {
        return status == CampaignStatus.ACTIVE && condition.isInPeriod(now);
    }

    /**
     * 적용 기간 안에서 잠시 멈춘 캠페인인지 판정한다. 매니페스트 요청을 거부할 때 끝난 캠페인과 구분하는 데 쓴다. 적용 기간 밖(시작 전·종료
     * 후)이면 일시 중지하지 않은 캠페인과 같게 기간 밖으로 응답하도록 일시 중지로 보지 않는다.
     *
     * @param now 판정 시각
     * @return 일시 중지 상태이고 적용 기간 안이면 true
     */
    public boolean isPausedAt(Instant now) {
        return status == CampaignStatus.PAUSED && condition.isInPeriod(now);
    }

    /**
     * 이 캠페인의 상태를 대상 상태로 바꿀 수 있는지 판정한다. 전이 규칙은 {@link CampaignStatus#canChangeTo} 를 따른다.
     *
     * @param target 바꿀 상태
     * @return 바꿀 수 있으면 true
     */
    public boolean canChangeStatusTo(CampaignStatus target) {
        return status.canChangeTo(target);
    }

    /**
     * 관리자가 상태를 바꾼다. 일시 중지·비활성이 되면 체크인 대상 판정과 매니페스트 발급에서 빠지고, 재개하면 다시 대상이 된다. 바꾸면
     * 마지막 변경 사유를 수동 변경으로 남기고, 지금과 같은 상태면 아무것도 바꾸지 않는다.
     *
     * @param target 바꿀 상태. null 불가
     * @param changedAt 바꾼 시각. null 불가
     * @throws IllegalStateException 바꿀 수 없는 상태인 경우. 호출하는 쪽이 {@link #canChangeStatusTo} 로 먼저 확인한다
     */
    public void changeStatus(CampaignStatus target, Instant changedAt) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(changedAt, "changedAt");
        if (!canChangeStatusTo(target)) {
            throw new IllegalStateException("캠페인 상태를 " + status + " 에서 " + target + " 로 바꿀 수 없습니다.");
        }
        if (status == target) {
            return;
        }
        this.status = target;
        this.lastChange = CampaignChange.manual(actionOfStatusChangeTo(target), changedAt);
    }

    /**
     * 관리자가 카나리 다음 단계를 시작한다. 승격 방식이 자동이어도 수동으로 승격할 수 있다. 마지막 변경 사유를 수동 승격으로 남긴다. (#161)
     *
     * <p>배포 중일 때만 승격한다. 일시 중지 중이면 실패가 늘어 멈췄을 수 있고, 적용 기간 전에 단계를 시작하면 자동 승격의 대기 시간이 기간
     * 시작 전에 흘러가 버린다.
     *
     * @param audience 다음 단계 시작 때 센 대상 수. null 불가
     * @param promotedAt 승격 시각. null 불가
     * @throws IllegalStateException 카나리 정책이 없거나, 배포 중이 아니거나, 마지막 단계인 경우. 호출하는 쪽이 먼저 확인한다
     */
    public void promote(StageAudience audience, Instant promotedAt) {
        Objects.requireNonNull(promotedAt, "promotedAt");
        startNextStage(audience, CampaignChange.manual(CampaignChangeAction.PROMOTED, promotedAt));
    }

    /**
     * 지금 자동 판정할 캠페인인지 본다. 판정해도 바뀔 일이 없는 캠페인의 결과를 읽지 않도록 스케줄러(#193)가 먼저 거른다.
     *
     * @param now 판정 시각
     * @return 배포 중이고 자동 중단 기준이 있거나, 최소 대기 시간이 지난 자동 승격의 다음 단계가 남아 있으면 true
     */
    public boolean awaitsRolloutJudgement(Instant now) {
        return isActiveAt(now)
                && getRollout().filter(found -> found.isAutoJudged(now)).isPresent();
    }

    /**
     * 카나리 현재 단계를 자동 판정한다. 배포 중인 카나리 캠페인만 판정하고, 정책이 없거나 일시 중지·비활성·적용 기간 밖이면 머문다. 판정
     * 규칙은 {@link CampaignRollout#judge} 를 따른다. (#193)
     *
     * @param currentStageResults 현재 단계에 새로 포함된 차량의 결과 수. null 불가
     * @param now 판정 시각. null 불가
     * @return 판정 결론
     */
    public RolloutJudgement judgeRollout(StageResults currentStageResults, Instant now) {
        Objects.requireNonNull(now, "now");
        if (!isActiveAt(now)) {
            return RolloutJudgement.STAY;
        }
        return getRollout().map(found -> found.judge(currentStageResults, now)).orElse(RolloutJudgement.STAY);
    }

    /**
     * 자동 판정이 실패율이 기준을 넘은 캠페인을 일시 중지한다. 재개는 관리자가 한다. 마지막 변경 사유에 자동 판정과 근거 수치를 남긴다.
     * (#161)
     *
     * @param verdictResults 판정 근거가 된 현재 단계 결과 수. null 불가
     * @param haltedAt 중단 시각. null 불가
     * @throws IllegalStateException 활성 상태가 아닌 경우. 호출하는 쪽이 {@link #judgeRollout} 으로 먼저 확인한다
     */
    public void haltAutomatically(StageResults verdictResults, Instant haltedAt) {
        Objects.requireNonNull(haltedAt, "haltedAt");
        if (status != CampaignStatus.ACTIVE) {
            throw new IllegalStateException("활성 상태가 아닌 캠페인은 자동 중단할 수 없습니다: " + id);
        }
        this.status = CampaignStatus.PAUSED;
        this.lastChange = CampaignChange.auto(CampaignChangeAction.PAUSED, haltedAt, verdictOf(verdictResults));
    }

    /**
     * 자동 판정이 카나리 다음 단계를 시작한다. 마지막 변경 사유에 자동 판정과 근거 수치를 남긴다. (#161)
     *
     * @param audience 다음 단계 시작 때 센 대상 수. null 불가
     * @param verdictResults 판정 근거가 된 현재 단계 결과 수. null 불가
     * @param promotedAt 승격 시각. null 불가
     * @throws IllegalStateException 카나리 정책이 없거나, 배포 중이 아니거나, 마지막 단계인 경우. 호출하는 쪽이 {@link #judgeRollout}
     *     으로 먼저 확인한다
     */
    public void promoteAutomatically(StageAudience audience, StageResults verdictResults, Instant promotedAt) {
        Objects.requireNonNull(promotedAt, "promotedAt");
        startNextStage(
                audience, CampaignChange.auto(CampaignChangeAction.PROMOTED, promotedAt, verdictOf(verdictResults)));
    }

    /**
     * 진행 중인 카나리 정책의 아직 시작하지 않은 단계 비율과 승격 방식·자동 중단 기준을 바꾼다. 일시 중지 중에도 바꿀 수 있어, 실패로 멈춘
     * 캠페인의 기준을 고친 뒤 재개할 수 있다. 상태 변경이 아니므로 마지막 변경 사유는 남기지 않는다. (#161)
     *
     * @param changedStages 바꾼 단계 비율. null 불가
     * @param changedPromotion 바꾼 승격 방식. null 불가
     * @param changedAutoHalt 바꾼 자동 중단 기준. null 이면 자동 중단을 쓰지 않는다
     * @throws IllegalStateException 카나리 정책이 없거나 비활성으로 끝난 캠페인인 경우. 호출하는 쪽이 먼저 확인한다
     * @throws InvalidValueException 단계 수가 다르거나 이미 시작한 단계의 비율이 다른 경우
     */
    public void changeRolloutPolicy(
            RolloutStages changedStages, RolloutPromotion changedPromotion, AutoHaltCondition changedAutoHalt) {
        CampaignRollout found =
                getRollout().orElseThrow(() -> new IllegalStateException("카나리 정책이 없는 캠페인은 정책을 바꿀 수 없습니다: " + id));
        if (status == CampaignStatus.INACTIVE) {
            throw new IllegalStateException("비활성 캠페인은 카나리 정책을 바꿀 수 없습니다: " + id);
        }
        found.changePolicy(changedStages, changedPromotion, changedAutoHalt);
    }

    /**
     * 같은 파일을 같은 대상 조건으로 배포하는 캠페인인지 판정한다. 적용 기간은 비교하지 않는다. (CAMPAIGN-POL-001)
     *
     * <p>조건이 일부만 겹치는 경우는 중복으로 보지 않는다. 한 차량이 여러 캠페인에 걸릴 때의 처리는 체크인 대상 판정에서 정한다.
     *
     * @param other 비교할 캠페인. 상태는 호출하는 쪽이 진행 중(활성·일시 중지) 캠페인만 골라 넘긴다
     * @return 파일과 대상 조건이 모두 같으면 true
     */
    // 카나리 정책은 비교하지 않는다. 같은 차량들에 같은 파일을 내보내는 캠페인이 둘 활성이면 단계 진행과 집계가 섞이기 때문이다 (#189)
    public boolean duplicates(Campaign other) {
        return artifactId.equals(other.artifactId) && condition.hasSameTargetAs(other.condition);
    }

    /**
     * @return 카나리 정책과 진행 상태. 정책 없이 전체에 배포하는 캠페인이면 빈 값
     */
    public Optional<CampaignRollout> getRollout() {
        return Optional.ofNullable(rollout).filter(found -> !found.isEmpty());
    }

    /**
     * @return 마지막 상태 변경 사유. 등록한 뒤 상태를 바꾼 적 없으면 빈 값
     */
    public Optional<CampaignChange> getLastChange() {
        return Optional.ofNullable(lastChange);
    }

    // 수동·자동 승격이 같은 확인을 거치게 한다
    private void startNextStage(StageAudience audience, CampaignChange change) {
        CampaignRollout found =
                getRollout().orElseThrow(() -> new IllegalStateException("카나리 정책이 없는 캠페인은 승격할 수 없습니다: " + id));
        if (!isActiveAt(change.changedAt())) {
            throw new IllegalStateException("배포 중이 아닌 캠페인은 승격할 수 없습니다: " + id);
        }
        found.startNextStage(audience, change.changedAt());
        this.lastChange = change;
    }

    // 결과 수는 차량 수라 int 범위를 넘지 않는다. 넘으면 잘린 값을 남기지 않고 실패한다
    private static RolloutVerdict verdictOf(StageResults results) {
        Objects.requireNonNull(results, "results");
        return new RolloutVerdict(Math.toIntExact(results.succeeded()), Math.toIntExact(results.failed()));
    }

    // 활성으로 바꾸는 것은 일시 중지에서 돌아오는 것뿐이다. 비활성은 되돌릴 수 없고, 같은 상태면 바꾸지 않는다
    private static CampaignChangeAction actionOfStatusChangeTo(CampaignStatus target) {
        return switch (target) {
            case ACTIVE -> CampaignChangeAction.RESUMED;
            case PAUSED -> CampaignChangeAction.PAUSED;
            case INACTIVE -> CampaignChangeAction.DEACTIVATED;
        };
    }
}
