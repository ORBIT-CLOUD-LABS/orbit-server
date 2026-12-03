package com.orbit.server.domain.campaign.domain.rollout;

import com.orbit.server.domain.campaign.domain.rollout.selection.FactoryPrioritySelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.RatioSelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.RegionPrioritySelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutSelector;
import com.orbit.server.global.error.InvalidValueException;
import com.orbit.server.global.error.Preconditions;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 카나리 선정 방식과, 우선 방식이면 먼저 채울 지역·공장 값. (#161)
 *
 * <p>우선 값은 방식이 정하는 한 종류(지역 또는 공장)뿐이라 컬렉션 하나에 둔다.
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RolloutSelection {

    private static final int MAX_LENGTH = 50;
    // RolloutStages 와 같은 이유로 한 번에 읽는다 (#155)
    private static final int BATCH_SIZE = 100;

    // MySQL 방언은 enum 을 네이티브 ENUM 타입으로 매핑하므로 VARCHAR 컬럼에 맞춘다
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "rollout_selection")
    private RolloutSelectionMethod method;

    // 밖에서 바꿀 수 없게 Lombok 대신 직접 만든 getPriorityValues() 로 읽는다
    @ElementCollection
    @BatchSize(size = BATCH_SIZE)
    @CollectionTable(name = "campaign_rollout_priority", joinColumns = @JoinColumn(name = "campaign_id"))
    @Column(name = "priority_value")
    private Set<String> priorityValues = new HashSet<>();

    /**
     * @param method 선정 방식
     * @param priorityValues 우선할 지역·공장. 우선 방식이면 1개 이상, {@link RolloutSelectionMethod#RATIO} 면 null 이거나 비어 있어야 한다.
     *     값마다 공백 불가, 50자 이하
     * @throws InvalidValueException 방식이 없거나, 방식과 우선 값이 맞지 않거나, 우선 값이 비어 있거나 50자를 넘는 경우
     */
    public RolloutSelection(RolloutSelectionMethod method, Set<String> priorityValues) {
        if (method == null) {
            throw new InvalidValueException("카나리 선정 방식은 비어 있을 수 없습니다.");
        }
        Set<String> values = copyOf(priorityValues);
        if (method.prioritizes() && values.isEmpty()) {
            throw new InvalidValueException("우선 선정 방식은 우선할 값이 1개 이상 있어야 합니다.");
        }
        if (!method.prioritizes() && !values.isEmpty()) {
            throw new InvalidValueException("비율 선정 방식은 우선할 값을 받지 않습니다.");
        }
        this.method = method;
        this.priorityValues = values;
    }

    /**
     * 우선 값이 캠페인 대상 안에 있는지 검증한다. 대상 밖 값은 우선해도 채울 차량이 없어 입력 실수로 본다.
     *
     * @param targetRegions 캠페인 대상 지역. 비어 있으면 전체
     * @param targetFactories 캠페인 대상 생산 공장. 비어 있으면 전체
     * @throws InvalidValueException 대상이 지정돼 있고 우선 값이 그 밖에 있는 경우
     */
    public void requirePrioritiesWithin(Set<String> targetRegions, Set<String> targetFactories) {
        Set<String> targets = switch (method) {
            case RATIO -> Set.of();
            case REGION_PRIORITY -> targetRegions;
            case FACTORY_PRIORITY -> targetFactories;
        };
        if (!targets.isEmpty() && !targets.containsAll(priorityValues)) {
            throw new InvalidValueException("우선할 값은 캠페인 대상 안에 있어야 합니다.");
        }
    }

    /**
     * @return 이 선정 방식과 우선 값으로 차량을 고르는 선정기
     */
    public RolloutSelector selector() {
        return switch (method) {
            case RATIO -> new RatioSelector();
            case REGION_PRIORITY -> new RegionPrioritySelector(priorityValues);
            case FACTORY_PRIORITY -> new FactoryPrioritySelector(priorityValues);
        };
    }

    /**
     * @return 우선할 지역·공장. 비율 방식이면 비어 있다. 수정할 수 없다
     */
    public Set<String> getPriorityValues() {
        return Collections.unmodifiableSet(priorityValues);
    }

    // JPA 가 컬렉션을 감싸 관리하므로 불변 컬렉션이 아닌 복사본을 둔다
    private static Set<String> copyOf(Set<String> values) {
        Set<String> copied = new HashSet<>();
        if (values == null) {
            return copied;
        }
        values.forEach(value -> copied.add(Preconditions.requireText(value, MAX_LENGTH, "우선할 값")));
        return copied;
    }
}
