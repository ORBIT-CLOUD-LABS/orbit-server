package com.orbit.server.domain.vehicle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.update.service.VehicleStateService;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import com.orbit.server.domain.vehicle.dto.command.RegisterVehicleCommand;
import com.orbit.server.domain.vehicle.dto.result.VehicleRegistrationResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;

/**
 * 데드락으로 롤백된 등록을 다시 시도하는지 확인한다. 실제 데드락은 삭제 표시 레코드와 동시 INSERT 의 시점이 맞아야 나서 재현이 들쭉날쭉하므로,
 * 차량 INSERT 다음 단계(상태 기록)가 데드락 예외로 실패하는 상황을 직접 만든다. (#261)
 *
 * <p>재시도마다 새 트랜잭션이 열려 앞 시도의 INSERT 가 롤백되는지 봐야 하므로 테스트를 트랜잭션으로 묶지 않는다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
// 트랜잭션 롤백에 기대지 않으므로 다른 DB 테스트에 데이터가 남지 않게 지운다. 토큰·상태는 FK 의 ON DELETE CASCADE 로 함께 지워진다
@Sql(statements = "DELETE FROM vehicle", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class VehicleRegistrationRetryTest {

    private static final RegisterVehicleCommand COMMAND = new RegisterVehicleCommand(
            new VehicleExternalId("vehicle-001"), new VehicleSpec("model-a", "hw-1", "KR", "factory-1"), "1.0.0");

    @Autowired
    private VehicleRegistrationService service;

    @MockitoSpyBean
    private VehicleStateService vehicleStateService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("VEHICLE-REQ-002: 등록이 데드락으로 롤백되면 새 트랜잭션으로 다시 시도해 성공한다")
    void retriesRegistrationRolledBackByDeadlock() {
        doThrow(new CannotAcquireLockException("deadlock"))
                .doCallRealMethod()
                .when(vehicleStateService)
                .recordCurrentVersion(any(), anyString());

        VehicleRegistrationResult result = service.register(COMMAND);

        assertThat(result.created()).isTrue();
        assertThat(countOf("vehicle")).isEqualTo(1);
        assertThat(countOf("vehicle_state")).isEqualTo(1);
        assertThat(countOf("vehicle_credential")).isEqualTo(1);
    }

    @Test
    @DisplayName("VEHICLE-REQ-002: 다시 시도해도 데드락이면 처음 시도를 포함해 세 번 시도한 뒤 데드락 예외로 실패하고 아무것도 남기지 않는다")
    void failsAfterRetriesWhenDeadlockPersists() {
        doThrow(new CannotAcquireLockException("deadlock"))
                .when(vehicleStateService)
                .recordCurrentVersion(any(), anyString());

        assertThatThrownBy(() -> service.register(COMMAND)).isInstanceOf(CannotAcquireLockException.class);

        verify(vehicleStateService, times(3)).recordCurrentVersion(any(), anyString());
        assertThat(countOf("vehicle")).isZero();
    }

    // 잠금 대기 시간 초과는 한 번에 오래 기다린 뒤라, 다시 시도하면 응답이 그만큼 더 늦어진다
    @Test
    @DisplayName("VEHICLE-REQ-002: 데드락이 아닌 잠금 실패는 다시 시도하지 않는다")
    void doesNotRetryOtherLockFailures() {
        doThrow(new PessimisticLockingFailureException("lock wait timeout"))
                .when(vehicleStateService)
                .recordCurrentVersion(any(), anyString());

        assertThatThrownBy(() -> service.register(COMMAND)).isInstanceOf(PessimisticLockingFailureException.class);

        verify(vehicleStateService, times(1)).recordCurrentVersion(any(), anyString());
    }

    private int countOf(String table) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
