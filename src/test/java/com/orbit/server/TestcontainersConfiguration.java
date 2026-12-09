package com.orbit.server;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * DB 테스트가 쓰는 MySQL 컨테이너.
 *
 * <p>스키마가 MySQL 전용 기능(검사 제약의 REGEXP_LIKE, 생성 컬럼, 세션 시간대)에 의존하므로 대체 DB 가 아닌 실제 MySQL 을 띄운다.
 *
 * <p>컨테이너는 테스트 JVM 에서 하나만 띄워 모든 테스트 컨텍스트가 함께 쓴다. 컨테이너를 Bean 으로 두면 컨텍스트 캐시 키가 다른 테스트
 * (다른 {@code properties}, {@code @AutoConfigureMockMvc}, {@code @MockitoBean} 등)마다 컨테이너를 새로 띄우고 Flyway 마이그레이션도
 * 처음부터 다시 돌린다. static 필드에 둔 같은 인스턴스를 Bean 으로 돌려줘도 Spring 은 컨텍스트가 닫힐 때 컨테이너 Bean 을 멈추므로, 캐시에서
 * 밀려나거나 {@code @DirtiesContext} 로 닫힌 컨텍스트 하나가 다른 컨텍스트의 DB 까지 멈춘다. 그래서 컨테이너는 Bean 으로 등록하지 않고
 * 접속 정보만 {@link DynamicPropertyRegistrar} 로 넘긴다. 컨테이너는 테스트 JVM 이 끝날 때 Testcontainers(Ryuk)가 지운다.
 *
 * <p>컨텍스트가 달라도 같은 DB 를 쓰므로, 트랜잭션 롤백에 기대지 않고 커밋하는 테스트는 끝난 뒤 자기 데이터를 지워야 한다.
 *
 * <p>캐시에 남은 컨텍스트마다 커넥션 풀을 열어 두므로 모든 풀이 이 컨테이너 하나의 연결 상한(MySQL 기본 151)을 나눠 쓴다. 컨텍스트 종류가
 * 크게 늘면 새 컨텍스트가 연결을 얻지 못할 수 있다. 컨테이너를 띄우지 못하면 이 클래스 초기화가 실패해, 원인은 처음 실패한 테스트에만 남고
 * 나머지 DB 테스트는 {@code NoClassDefFoundError} 로만 실패한다.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    // 기존 CI 테스트 DB 와 같은 버전으로 맞춘다
    private static final DockerImageName MYSQL_IMAGE = DockerImageName.parse("mysql:8.4");

    private static final MySQLContainer MYSQL = new MySQLContainer(MYSQL_IMAGE);

    static {
        MYSQL.start();
    }

    /** 앱 스키마 밖에서 DB 를 직접 다루는 테스트(마이그레이션 테스트 등)가 접속 정보를 얻는 데 쓴다. */
    public static MySQLContainer mysql() {
        return MYSQL;
    }

    @Bean
    DynamicPropertyRegistrar mysqlProperties() {
        return registry -> {
            registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
            registry.add("spring.datasource.username", MYSQL::getUsername);
            registry.add("spring.datasource.password", MYSQL::getPassword);
        };
    }
}
