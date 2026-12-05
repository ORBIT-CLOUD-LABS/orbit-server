package com.orbit.server.domain.vehicle.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.TestcontainersConfiguration;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/**
 * 생산 공장 컬럼을 추가하는 V10 마이그레이션이 기존 차량과 직전 버전 코드의 등록을 UNKNOWN 으로 채우는지 확인한다. (#159)
 * 그 DEFAULT 를 없애는 V19 뒤에는 생산 공장 없는 등록을 거부하는지도 확인한다. (#182)
 *
 * <p>앱이 쓰는 스키마는 이미 최신 버전이므로, 같은 MySQL 컨테이너에 빈 스키마를 따로 만들어 확인할 버전까지만 올린다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class VehicleFactoryMigrationTest {

    private static final String SCHEMA = "vehicle_factory_migration";
    private static final MigrationVersion BEFORE_FACTORY = MigrationVersion.fromVersion("9");
    private static final MigrationVersion ADD_FACTORY = MigrationVersion.fromVersion("10");
    private static final MigrationVersion DROP_FACTORY_DEFAULT = MigrationVersion.fromVersion("19");
    // 스키마를 만들고 지우려면 테스트 DB 사용자에게 없는 권한이 필요하다. 컨테이너는 root 비밀번호를 같은 값으로 둔다
    private static final String ROOT = "root";
    private static final int MYSQL_PORT = 3306;

    @Autowired
    private MySQLContainer mysql;

    @BeforeEach
    void createSchema() throws SQLException {
        execute(serverUrl(), "CREATE DATABASE " + SCHEMA);
    }

    @AfterEach
    void dropSchema() throws SQLException {
        execute(serverUrl(), "DROP DATABASE IF EXISTS " + SCHEMA);
    }

    @Test
    @DisplayName("VEHICLE-REQ-002: 이미 등록된 차량의 생산 공장은 UNKNOWN 으로 채운다")
    void fillsExistingVehiclesWithUnknown() throws SQLException {
        flyway(BEFORE_FACTORY).migrate();
        insertVehicleWithoutFactory("vehicle-001");

        flyway(ADD_FACTORY).migrate();

        assertThat(factoryOf("vehicle-001")).isEqualTo("UNKNOWN");
    }

    @Test
    @DisplayName("VEHICLE-REQ-002: 생산 공장을 모르는 직전 버전 코드가 등록해도 실패하지 않고 UNKNOWN 으로 저장한다")
    void acceptsInsertWithoutFactory() throws SQLException {
        flyway(ADD_FACTORY).migrate();

        insertVehicleWithoutFactory("vehicle-001");

        assertThat(factoryOf("vehicle-001")).isEqualTo("UNKNOWN");
    }

    @Test
    @DisplayName("VEHICLE-REQ-002: DEFAULT 를 없앤 뒤에는 생산 공장 없는 등록을 UNKNOWN 으로 채우지 않고 거부한다")
    void rejectsInsertWithoutFactoryAfterDefaultDropped() throws SQLException {
        flyway(DROP_FACTORY_DEFAULT).migrate();

        // MySQL strict 모드는 DEFAULT 없는 NOT NULL 컬럼을 빼고 INSERT 하면 "doesn't have a default value" 로 거부한다
        assertThatThrownBy(() -> insertVehicleWithoutFactory("vehicle-001"))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("Field 'factory' doesn't have a default value");
    }

    @Test
    @DisplayName("VEHICLE-REQ-002: DEFAULT 를 없애도 UNKNOWN 으로 채워 둔 차량의 생산 공장은 그대로다")
    void keepsUnknownFactoryAfterDefaultDropped() throws SQLException {
        flyway(ADD_FACTORY).migrate();
        insertVehicleWithoutFactory("vehicle-001");

        flyway(DROP_FACTORY_DEFAULT).migrate();

        assertThat(factoryOf("vehicle-001")).isEqualTo("UNKNOWN");
    }

    private Flyway flyway(MigrationVersion target) {
        return Flyway.configure()
                .dataSource(schemaUrl(), ROOT, mysql.getPassword())
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }

    private void insertVehicleWithoutFactory(String externalId) throws SQLException {
        execute(
                schemaUrl(),
                "INSERT INTO vehicle (external_id, model, hw_version, region) VALUES ('%s', 'model-a', 'hw-1', 'KR')"
                        .formatted(externalId));
    }

    private String factoryOf(String externalId) throws SQLException {
        try (Connection connection = DriverManager.getConnection(schemaUrl(), ROOT, mysql.getPassword());
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(
                        "SELECT factory FROM vehicle WHERE external_id = '%s'".formatted(externalId))) {
            result.next();
            return result.getString(1);
        }
    }

    private void execute(String url, String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(url, ROOT, mysql.getPassword());
                Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private String serverUrl() {
        return urlOf("");
    }

    private String schemaUrl() {
        return urlOf(SCHEMA);
    }

    // 컨테이너가 TLS 없이 뜨므로 root 의 caching_sha2_password 인증에 공개 키 조회를 허용한다
    private String urlOf(String database) {
        return "jdbc:mysql://%s:%d/%s?useSSL=false&allowPublicKeyRetrieval=true"
                .formatted(mysql.getHost(), mysql.getMappedPort(MYSQL_PORT), database);
    }
}
