package com.orbit.server.domain.vehicle.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.vehicle.domain.Vehicle;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import com.orbit.server.domain.vehicle.dto.projection.VehicleSpecCount;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import java.util.UUID;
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
class VehicleRepositoryTest {

    private static final VehicleExternalId EXTERNAL_ID = new VehicleExternalId("vehicle-001");
    private static final VehicleSpec SPEC = new VehicleSpec("model-a", "hw-1", "KR", "factory-1");

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("VEHICLE-POL-003: 등록한 차량을 식별자로 잠그며 조회한다")
    void locksSavedVehicle() {
        Vehicle saved = vehicleRepository.save(new Vehicle(EXTERNAL_ID, SPEC));

        Optional<Vehicle> locked = vehicleRepository.lockByExternalId(EXTERNAL_ID);

        assertThat(locked).map(Vehicle::getId).contains(saved.getId());
    }

    @Test
    @DisplayName("VEHICLE-REQ-002: 처음 등록하는 차량이면 빈 값을 돌려준다")
    void lockReturnsEmptyForNewVehicle() {
        vehicleRepository.save(new Vehicle(EXTERNAL_ID, SPEC));

        assertThat(vehicleRepository.lockByExternalId(new VehicleExternalId("vehicle-002")))
                .isEmpty();
    }

    @Test
    @DisplayName("VEHICLE-REQ-002: 재등록하면 차종·HW 버전·지역·생산 공장을 새 값으로 저장한다")
    void savesReregisteredSpec() {
        Vehicle vehicle = vehicleRepository.save(new Vehicle(EXTERNAL_ID, SPEC));

        vehicle.reregister(new VehicleSpec("model-b", "hw-2", "US", "factory-2"));
        entityManager.flush();

        Object[] row = (Object[]) entityManager
                .createNativeQuery("SELECT model, hw_version, region, factory FROM vehicle WHERE id = :id")
                .setParameter("id", vehicle.getId())
                .getSingleResult();
        assertThat(row).containsExactly("model-b", "hw-2", "US", "factory-2");
    }

    @Test
    @DisplayName("#190: 이 차종의 차량을 스펙 조합별로 센다")
    void countsVehiclesBySpec() {
        saveVehicles(
                new VehicleSpec("model-a", "hw-1", "KR", "factory-1"),
                new VehicleSpec("model-a", "hw-1", "KR", "factory-1"),
                new VehicleSpec("model-a", "hw-2", "US", "factory-1"),
                new VehicleSpec("model-b", "hw-1", "KR", "factory-1"));

        assertThat(vehicleRepository.countBySpecOfModel("model-a"))
                .containsExactlyInAnyOrder(
                        new VehicleSpecCount("model-a", "hw-1", "KR", "factory-1", 2),
                        new VehicleSpecCount("model-a", "hw-2", "US", "factory-1", 1));
    }

    @Test
    @DisplayName("#190: 대소문자·끝 공백만 다른 값은 다른 묶음으로 센다")
    void separatesValuesDifferingOnlyInCaseOrTrailingSpace() {
        saveVehicles(
                new VehicleSpec("model-a", "hw-1", "KR", "factory-1"),
                new VehicleSpec("model-a", "hw-1", "kr", "factory-1"),
                new VehicleSpec("model-a", "hw-1", "KR ", "factory-1"));

        assertThat(vehicleRepository.countBySpecOfModel("model-a"))
                .containsExactlyInAnyOrder(
                        new VehicleSpecCount("model-a", "hw-1", "KR", "factory-1", 1),
                        new VehicleSpecCount("model-a", "hw-1", "kr", "factory-1", 1),
                        new VehicleSpecCount("model-a", "hw-1", "KR ", "factory-1", 1));
    }

    @Test
    @DisplayName("#190: 이 차종의 차량이 없으면 빈 목록이다")
    void countsNothingWithoutVehiclesOfModel() {
        saveVehicles(new VehicleSpec("model-b", "hw-1", "KR", "factory-1"));

        assertThat(vehicleRepository.countBySpecOfModel("model-a")).isEmpty();
    }

    private void saveVehicles(VehicleSpec... specs) {
        for (VehicleSpec spec : specs) {
            vehicleRepository.save(new Vehicle(new VehicleExternalId("vehicle-" + UUID.randomUUID()), spec));
        }
    }
}
