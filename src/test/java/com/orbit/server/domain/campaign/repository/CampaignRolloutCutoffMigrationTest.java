package com.orbit.server.domain.campaign.repository;

import static org.assertj.core.api.Assertions.assertThat;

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
 * 카나리 경계를 필수로 만드는 V20 마이그레이션이 경계 없이 남은 정책 캠페인을 현재 단계 비율로 채우는지 확인한다. (#201)
 *
 * <p>앱이 쓰는 스키마는 이미 최신 버전이므로, 같은 MySQL 컨테이너에 빈 스키마를 따로 만들어 확인할 버전까지만 올린다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CampaignRolloutCutoffMigrationTest {

    private static final String SCHEMA = "campaign_rollout_cutoff_migration";
    private static final MigrationVersion BEFORE_REQUIRE_CUTOFF = MigrationVersion.fromVersion("19");
    private static final MigrationVersion REQUIRE_CUTOFF = MigrationVersion.fromVersion("20");
    // 스키마를 만들고 지우려면 테스트 DB 사용자에게 없는 권한이 필요하다. 컨테이너는 root 비밀번호를 같은 값으로 둔다
    private static final String ROOT = "root";
    private static final int MYSQL_PORT = 3306;
    private static final String SIGNATURE = "A".repeat(86) + "==";

    @Autowired
    private MySQLContainer mysql;

    @BeforeEach
    void createSchema() throws SQLException {
        execute(serverUrl(), "CREATE DATABASE " + SCHEMA);
        flyway(BEFORE_REQUIRE_CUTOFF).migrate();
        execute(
                schemaUrl(),
                "INSERT INTO artifact (id, model, version, sha256, size_bytes, path, signature, key_id)"
                        + " VALUES (1, 'model-a', '1.0.0', '%s', 1, '/firmware/model-a/1.0.0/firmware.bin', '%s', 'v1')"
                                .formatted("a".repeat(64), SIGNATURE));
    }

    @AfterEach
    void dropSchema() throws SQLException {
        execute(serverUrl(), "DROP DATABASE IF EXISTS " + SCHEMA);
    }

    @Test
    @DisplayName("#201: 경계 없이 남은 정책 캠페인은 현재 단계 비율로 두 경계를 채운다")
    void fillsMissingCutoffsWithCurrentStagePercent() throws SQLException {
        insertRolloutCampaign(1, 2, "NULL", "NULL");

        flyway(REQUIRE_CUTOFF).migrate();

        // 2단계 10% = 버킷 100,000
        assertThat(cutoffsOf(1)).isEqualTo("100000/100000");
    }

    @Test
    @DisplayName("#201: 이미 경계가 있는 정책 캠페인의 경계는 바꾸지 않는다")
    void keepsStoredCutoffs() throws SQLException {
        insertRolloutCampaign(1, 2, "250000", "50000");

        flyway(REQUIRE_CUTOFF).migrate();

        assertThat(cutoffsOf(1)).isEqualTo("250000/50000");
    }

    @Test
    @DisplayName("#201: 정책 없는 캠페인의 경계는 비워 둔다")
    void keepsCutoffsEmptyWithoutRollout() throws SQLException {
        execute(
                schemaUrl(),
                "INSERT INTO campaign (id, artifact_id, name, model, start_at, end_at, status)"
                        + " VALUES (1, 1, 'campaign', 'model-a', '2026-10-01', '2026-10-02', 'ACTIVE')");

        flyway(REQUIRE_CUTOFF).migrate();

        assertThat(cutoffsOf(1)).isEqualTo("null/null");
    }

    // 단계는 1% → 10% → 100%
    private void insertRolloutCampaign(long id, int currentStage, String priorityCutoff, String generalCutoff)
            throws SQLException {
        execute(
                schemaUrl(),
                ("INSERT INTO campaign (id, artifact_id, name, model, start_at, end_at, status, rollout_selection,"
                                + " rollout_promotion, rollout_current_stage, rollout_stage_started_at,"
                                + " rollout_priority_cutoff, rollout_general_cutoff)"
                                + " VALUES (%d, 1, 'campaign', 'model-a', '2026-10-01', '2026-10-02', 'ACTIVE',"
                                + " 'RATIO', 'MANUAL', %d, '2026-10-01', %s, %s)")
                        .formatted(id, currentStage, priorityCutoff, generalCutoff));
        execute(
                schemaUrl(),
                "INSERT INTO campaign_rollout_stage (campaign_id, stage_order, cumulative_percent)"
                        + " VALUES (%d, 0, 1), (%d, 1, 10), (%d, 2, 100)".formatted(id, id, id));
    }

    private String cutoffsOf(long campaignId) throws SQLException {
        try (Connection connection = DriverManager.getConnection(schemaUrl(), ROOT, mysql.getPassword());
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(
                        "SELECT rollout_priority_cutoff, rollout_general_cutoff FROM campaign WHERE id = %d"
                                .formatted(campaignId))) {
            result.next();
            return result.getString(1) + "/" + result.getString(2);
        }
    }

    private Flyway flyway(MigrationVersion target) {
        return Flyway.configure()
                .dataSource(schemaUrl(), ROOT, mysql.getPassword())
                .locations("classpath:db/migration")
                .target(target)
                .load();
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
