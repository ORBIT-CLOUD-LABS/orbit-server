package com.orbit.server.domain.vehicle.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/**
 * OTA 서버에 등록한 차량.
 *
 * <p>체크인마다 바뀌는 현재 상태는 쓰기가 잦아 별도 Aggregate(VehicleState)로 분리한다. 여기에는 등록 시 갱신하는 정보만 둔다.
 */
@Entity
@Table(name = "vehicle")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Vehicle {

    // 토큰·상태처럼 차량에 딸린 데이터를 저장할 때 참조한다. 저장 전이면 null
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Embedded
    private VehicleExternalId externalId;

    @Embedded
    private VehicleSpec spec;

    @Generated
    @Column(name = "created_at")
    private Instant createdAt;

    // 수정 시각은 DB 의 ON UPDATE 로 갱신한다
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "updated_at")
    private Instant updatedAt;

    /**
     * 차량을 등록한다.
     *
     * @param externalId 차량이 보내는 식별자. null 불가
     * @param spec 차종·HW 버전·지역·생산 공장. null 불가
     */
    public Vehicle(VehicleExternalId externalId, VehicleSpec spec) {
        this.externalId = Objects.requireNonNull(externalId, "externalId");
        this.spec = Objects.requireNonNull(spec, "spec");
    }

    /**
     * 재등록한 차량의 차종·HW 버전·지역·생산 공장을 바꾼다. 이 값은 등록 때만 받으므로 바뀌면 재등록으로 반영한다. (VEHICLE-REQ-002)
     *
     * @param spec 새 차종·HW 버전·지역·생산 공장. null 불가
     */
    public void reregister(VehicleSpec spec) {
        this.spec = Objects.requireNonNull(spec, "spec");
    }
}
