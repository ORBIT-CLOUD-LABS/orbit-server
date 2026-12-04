package com.orbit.server.domain.vehicle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.vehicle.domain.Vehicle;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import com.orbit.server.domain.vehicle.dto.projection.VehicleProfile;
import com.orbit.server.domain.vehicle.repository.VehicleRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class VehicleQueryServiceTest {

    @Autowired
    private VehicleQueryService service;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Test
    @DisplayName("VEHICLE-REQ-001: 차량 식별자로 차량 ID 와 차종·HW 버전·지역·생산 공장을 조회한다")
    void getsProfileByExternalId() {
        Vehicle vehicle = vehicleRepository.save(new Vehicle(
                new VehicleExternalId("vehicle-001"), new VehicleSpec("model-a", "hw-1", "KR", "factory-1")));

        assertThat(service.getProfile("vehicle-001"))
                .isEqualTo(new VehicleProfile(vehicle.getId(), "vehicle-001", "model-a", "hw-1", "KR", "factory-1"));
    }

    @Test
    @DisplayName("#190: 요청 식별자의 대소문자가 달라도 등록 때 저장한 식별자를 돌려준다")
    void returnsStoredExternalIdForCaseDifferentRequest() {
        vehicleRepository.save(
                new Vehicle(new VehicleExternalId("VIN-ABC"), new VehicleSpec("model-a", "hw-1", "KR", "factory-1")));

        assertThat(service.getProfile("vin-abc").externalId()).isEqualTo("VIN-ABC");
    }

    @Test
    @DisplayName("VEHICLE-REQ-001: 등록하지 않은 차량이면 데이터가 어긋난 것이므로 서버 오류다")
    void failsForUnregisteredVehicle() {
        assertThatThrownBy(() -> service.getProfile("vehicle-404")).isInstanceOf(IllegalStateException.class);
    }
}
