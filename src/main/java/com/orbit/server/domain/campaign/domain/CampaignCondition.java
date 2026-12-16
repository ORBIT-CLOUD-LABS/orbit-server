package com.orbit.server.domain.campaign.domain;

import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import java.time.Instant;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 차량이 캠페인 대상인지 판정하는 조건. 대상 차량({@link CampaignTarget})·현재 버전 범위·적용 기간을 모두 만족해야 대상이다.
 *
 * <p>판정 규칙이 이 조건들을 함께 보므로 하나로 묶는다.
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CampaignCondition {

    @Embedded
    private CampaignTarget target;

    // Hibernate 가 null 로 채울 수 있어 Lombok 대신 직접 만든 getCurrentVersionRange() 로 읽는다
    @Embedded
    private VersionRange currentVersionRange;

    @Embedded
    private CampaignPeriod period;

    /**
     * @param target 대상 차량. null 불가
     * @param currentVersionRange 대상 차량의 현재 버전 범위. null 불가 (범위 제한이 없으면 {@link VersionRange#unbounded()})
     * @param period 적용 기간. null 불가
     */
    public CampaignCondition(CampaignTarget target, VersionRange currentVersionRange, CampaignPeriod period) {
        this.target = Objects.requireNonNull(target, "target");
        this.currentVersionRange = Objects.requireNonNull(currentVersionRange, "currentVersionRange");
        this.period = Objects.requireNonNull(period, "period");
    }

    // 대상 컬렉션을 지금 읽어 엔티티와 끊긴 복사본을 만든다. 트랜잭션 밖에서 판정해도 지연 로딩하지 않게 한다 (#273)
    CampaignCondition copy() {
        return new CampaignCondition(target.copy(), getCurrentVersionRange(), period);
    }

    /**
     * 적용 기간을 뺀 대상 조건(대상 차량·현재 버전 범위)이 같은지 판정한다. 현재 버전 범위는 표기가 아니라 비교 규칙으로
     * 비교한다. (CAMPAIGN-POL-001)
     *
     * @param other 비교할 조건
     * @return 대상 조건이 모두 같으면 true
     */
    boolean hasSameTargetAs(CampaignCondition other) {
        return target.equals(other.target) && getCurrentVersionRange().isSameRangeAs(other.getCurrentVersionRange());
    }

    /**
     * 차량이 대상 조건과 적용 기간을 모두 만족하는지 판정한다. (VEHICLE-POL-001)
     *
     * @param vehicle 판정할 차량
     * @param now 판정 시각
     * @return 대상 차량·현재 버전 범위·적용 기간을 모두 만족하면 true
     */
    // 기간 밖 캠페인은 대상 컬렉션을 읽지 않도록 메모리에서 끝나는 기간 판정을 먼저 한다 (#155)
    boolean matches(TargetVehicle vehicle, Instant now) {
        return period.contains(now) && includes(vehicle);
    }

    /**
     * 적용 기간을 빼고 차량이 대상 조건(대상 차량·현재 버전 범위)을 만족하는지 판정한다.
     *
     * @param vehicle 판정할 차량
     * @return 대상 차량·현재 버전 범위를 모두 만족하면 true
     */
    boolean includes(TargetVehicle vehicle) {
        return target.includes(vehicle.attributes()) && getCurrentVersionRange().contains(vehicle.currentVersion());
    }

    /**
     * 시각이 적용 기간 안인지 판정한다. (MANIFEST-POL-001)
     *
     * @param now 판정 시각
     * @return 시작 시각 이상, 종료 시각 미만이면 true
     */
    boolean isInPeriod(Instant now) {
        return period.contains(now);
    }

    /**
     * 대상 차량의 현재 버전 범위.
     *
     * <p>Hibernate 는 컬럼이 모두 NULL 인 embeddable 을 null 로 채우므로, 필드를 직접 쓰지 않고 이 메서드로 읽는다.
     *
     * @return 현재 버전 범위. 제한이 없으면 {@link VersionRange#unbounded()}
     */
    public VersionRange getCurrentVersionRange() {
        if (currentVersionRange == null) {
            return VersionRange.unbounded();
        }
        return currentVersionRange;
    }
}
