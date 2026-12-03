package com.orbit.server.domain.campaign.domain;

import com.orbit.server.global.error.InvalidValueException;
import com.orbit.server.global.error.Preconditions;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.JoinColumn;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.BatchSize;

/**
 * 캠페인 대상 차량의 차종·HW 버전·지역·생산 공장.
 *
 * <p>HW 버전·지역·생산 공장(대상 컬렉션)은 비어 있으면 전체가 대상이다. 행이 없는 것으로 "전체"를 표현하므로 별도 플래그를 두지 않는다.
 * 다른 클래스의 주석은 이 셋을 나열하지 않고 "대상 컬렉션"이라 부른다.
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CampaignTarget {

    private static final int MAX_LENGTH = 50;
    private static final int BATCH_SIZE = 100;

    @Column(name = "model")
    private String model;

    // 밖에서 바꿀 수 없게 Lombok 대신 직접 만든 getHwVersions()·getRegions()·getFactories() 로 읽는다.
    // 체크인·중복 판정이 차종의 활성 캠페인마다 대상 컬렉션을 읽으므로, 한 캠페인의 컬렉션을 읽을 때 함께 조회한 캠페인 몫을 한 번에 읽는다.
    // 크기는 한 차종의 활성 캠페인 수보다 넉넉히 잡는다 (#155)
    @ElementCollection
    @BatchSize(size = BATCH_SIZE)
    @CollectionTable(name = "campaign_target_hw_version", joinColumns = @JoinColumn(name = "campaign_id"))
    @Column(name = "hw_version")
    private Set<String> hwVersions = new HashSet<>();

    @ElementCollection
    @BatchSize(size = BATCH_SIZE)
    @CollectionTable(name = "campaign_target_region", joinColumns = @JoinColumn(name = "campaign_id"))
    @Column(name = "region")
    private Set<String> regions = new HashSet<>();

    @ElementCollection
    @BatchSize(size = BATCH_SIZE)
    @CollectionTable(name = "campaign_target_factory", joinColumns = @JoinColumn(name = "campaign_id"))
    @Column(name = "factory")
    private Set<String> factories = new HashSet<>();

    /**
     * @param model 대상 차종. 공백 불가, 50자 이하
     * @param hwVersions 대상 HW 버전. null 이거나 비어 있으면 전체
     * @param regions 대상 지역. null 이거나 비어 있으면 전체
     * @param factories 대상 생산 공장. null 이거나 비어 있으면 전체
     * @throws InvalidValueException 차종이나 HW 버전·지역·생산 공장 값이 비어 있거나 50자를 넘는 경우
     */
    public CampaignTarget(String model, Set<String> hwVersions, Set<String> regions, Set<String> factories) {
        this.model = Preconditions.requireText(model, MAX_LENGTH, "대상 차종");
        this.hwVersions = copyOf(hwVersions, "대상 HW 버전");
        this.regions = copyOf(regions, "대상 지역");
        this.factories = copyOf(factories, "대상 생산 공장");
    }

    /**
     * 차량의 차종·HW 버전·지역·생산 공장이 대상에 드는지 판정한다. HW 버전·지역·생산 공장은 비어 있으면 전체가 대상이다.
     * (VEHICLE-POL-001)
     *
     * @param vehicle 판정할 차량
     * @return 차종이 같고 HW 버전·지역·생산 공장이 모두 대상에 들면 true
     */
    boolean includes(TargetVehicle vehicle) {
        return includes(vehicle.model(), vehicle.hwVersion(), vehicle.region(), vehicle.factory());
    }

    /**
     * 현재 버전 없이 차량 스펙만으로 대상에 드는지 판정한다. 카나리 단계를 시작할 때 대상 차량 수를 세는 데 쓴다. 규칙은
     * {@link #includes(TargetVehicle)} 와 같다.
     *
     * @param model 차종
     * @param hwVersion HW 버전
     * @param region 지역
     * @param factory 생산 공장
     * @return 차종이 같고 HW 버전·지역·생산 공장이 모두 대상에 들면 true
     */
    // 스펙 네 값을 묶을 타입은 현재 버전까지 요구하는 TargetVehicle 뿐이라, 묶음별 수에서 판정하도록 값을 따로 받는다
    public boolean includes(String model, String hwVersion, String region, String factory) {
        return this.model.equals(model)
                && includesOrAll(hwVersions, hwVersion)
                && includesOrAll(regions, region)
                && includesOrAll(factories, factory);
    }

    /**
     * @return 대상 HW 버전. 비어 있으면 전체. 수정할 수 없다
     */
    public Set<String> getHwVersions() {
        return Collections.unmodifiableSet(hwVersions);
    }

    /**
     * @return 대상 지역. 비어 있으면 전체. 수정할 수 없다
     */
    public Set<String> getRegions() {
        return Collections.unmodifiableSet(regions);
    }

    /**
     * @return 대상 생산 공장. 비어 있으면 전체. 수정할 수 없다
     */
    public Set<String> getFactories() {
        return Collections.unmodifiableSet(factories);
    }

    private static boolean includesOrAll(Set<String> targets, String value) {
        return targets.isEmpty() || targets.contains(value);
    }

    // 중복 캠페인 판정에 쓴다. HW 버전·지역·생산 공장은 순서와 무관하게 집합으로 비교한다
    @Override
    public boolean equals(Object o) {
        if (!(o instanceof CampaignTarget other)) {
            return false;
        }
        return model.equals(other.model)
                && hwVersions.equals(other.hwVersions)
                && regions.equals(other.regions)
                && factories.equals(other.factories);
    }

    @Override
    public int hashCode() {
        return Objects.hash(model, hwVersions, regions, factories);
    }

    // JPA 가 컬렉션을 감싸 관리하므로 불변 컬렉션이 아닌 복사본을 둔다
    private static Set<String> copyOf(Set<String> values, String name) {
        Set<String> copied = new HashSet<>();
        if (values == null) {
            return copied;
        }
        values.forEach(value -> copied.add(Preconditions.requireText(value, MAX_LENGTH, name)));
        return copied;
    }
}
