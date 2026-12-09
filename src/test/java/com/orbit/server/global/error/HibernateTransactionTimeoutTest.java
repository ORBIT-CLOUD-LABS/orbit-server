package com.orbit.server.global.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchException;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.vehicle.domain.Vehicle;
import com.orbit.server.domain.vehicle.repository.VehicleRepository;
import jakarta.persistence.EntityManager;
import org.hibernate.TransactionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 실제 Hibernate 가 트랜잭션 시간 초과로 던지는 예외를 {@link GlobalExceptionHandler} 가 503 으로 바꾸는지 확인한다. (#246)
 *
 * <p>Hibernate 는 시간 초과를 예외 문장으로만 알리므로, 버전을 올려 문장이나 형태가 바뀌면 이 테스트가 먼저 실패한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class HibernateTransactionTimeoutTest {

    private static final int TIMEOUT_SECONDS = 1;

    // 한 번은 트랜잭션 시간보다 짧고 두 번 합치면 넘는 길이
    private static final double SLEEP_SECONDS = TIMEOUT_SECONDS * 0.6;

    // 행이 없어도 조회 SQL 은 실행되므로 데이터를 준비하지 않는다
    private static final long MISSING_ID = Long.MAX_VALUE;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private EntityManager em;

    @Autowired
    private VehicleRepository vehicleRepository;

    private TransactionTemplate transaction;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        transaction.setTimeout(TIMEOUT_SECONDS);
    }

    // 쿼리를 만들 때는 Spring 이 먼저 기한을 확인해 TransactionTimedOutException 을 던지므로, 쿼리를 만들지 않는 조회로 Hibernate 의
    // 확인에 걸리게 한다. 운영에서 난 엔티티 컬렉션 지연 로딩도 쿼리를 만들지 않는 경로다
    @Test
    @DisplayName("Repository 를 거치지 않은 조회가 시간 초과로 실패하면 감싸지지 않은 TransactionException 이 되고 503 으로 응답한다")
    void respondsServiceUnavailableForUnwrappedTimeout() {
        Exception thrown = catchException(() -> transaction.executeWithoutResult(status -> {
            spendTransactionTime();
            em.find(Vehicle.class, MISSING_ID);
        }));

        assertThat(thrown).isInstanceOf(TransactionException.class);
        assertThat(handle(thrown)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("Repository 를 거친 조회가 시간 초과로 실패하면 JpaSystemException 으로 감싸지고 503 으로 응답한다")
    void respondsServiceUnavailableForWrappedTimeout() {
        Exception thrown = catchException(() -> transaction.executeWithoutResult(status -> {
            spendTransactionTime();
            vehicleRepository.findById(MISSING_ID);
        }));

        assertThat(thrown).isInstanceOf(JpaSystemException.class).hasCauseInstanceOf(TransactionException.class);
        assertThat(handle(thrown)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    // 느린 쿼리가 트랜잭션 시간을 다 쓴 상황을 만든다. 한 번에 시간 제한을 넘기면 드라이버의 문장 타임아웃(QueryTimeoutException)으로
    // 끊기므로, 문장마다 제한보다 짧게 두 번 나눠 트랜잭션 시간만 넘긴다
    private void spendTransactionTime() {
        for (int i = 0; i < 2; i++) {
            em.createNativeQuery("SELECT SLEEP(:seconds)")
                    .setParameter("seconds", SLEEP_SECONDS)
                    .getSingleResult();
        }
    }

    private static HttpStatusCode handle(Exception thrown) {
        return new GlobalExceptionHandler()
                .handleHibernateTransactionFailure(thrown)
                .getStatusCode();
    }
}
