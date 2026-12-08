package com.orbit.server.domain.update.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.global.error.CommonErrorCode;
import com.zaxxer.hikari.HikariConfigMXBean;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 커넥션 풀이 바닥났을 때 체크인이 실제 요청 흐름(보안 필터의 토큰 확인 포함)에서 503 으로 응답하는지 검증한다. (#234)
 *
 * <p>테스트가 풀의 커넥션을 모두 쥐어 요청이 대기 상한에 걸리게 한다. 테스트 트랜잭션이 있으면 요청이 그 커넥션을 함께 써 버리므로
 * {@code @Transactional} 을 붙이지 않는다. 풀 설정을 속성으로 바꾸면 컨텍스트와 DB 컨테이너를 새로 띄우므로, 공유 컨텍스트의 풀에서
 * 대기 상한만 잠시 줄였다가 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
// 트랜잭션 롤백에 기대지 않으므로 다른 DB 테스트에 데이터가 남지 않게 지운다. 차량 하위 테이블은 FK 의 ON DELETE CASCADE 로 함께 지워진다
@Sql(statements = "DELETE FROM vehicle", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class CheckInOverloadTest {

    // application-test.yml 의 orbit.enrollment.key
    private static final String ENROLLMENT_KEY = "test-enrollment-key";
    private static final String VEHICLE_ID = "vehicle-overload";
    // Hikari 가 허용하는 가장 짧은 대기 상한
    private static final long SHORTEST_CONNECTION_TIMEOUT_MILLIS = 250;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private HikariDataSource dataSource;

    @Test
    @DisplayName("#234: DB 커넥션을 받지 못한 체크인은 500 이 아닌 503 SERVICE_UNAVAILABLE 로 응답한다")
    void respondsServiceUnavailableWhenConnectionPoolIsExhausted() throws Exception {
        String token = register();
        HikariConfigMXBean pool = dataSource.getHikariConfigMXBean();
        long originalTimeout = pool.getConnectionTimeout();
        List<Connection> held = holdAllConnections(pool.getMaximumPoolSize());
        pool.setConnectionTimeout(SHORTEST_CONNECTION_TIMEOUT_MILLIS);
        try {
            mockMvc.perform(post("/api/v1/vehicles/{vehicleId}/check-in", VEHICLE_ID)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"currentVersion": "1.0.0"}"""))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value(CommonErrorCode.SERVICE_UNAVAILABLE.getCode()));
        } finally {
            pool.setConnectionTimeout(originalTimeout);
            for (Connection connection : held) {
                connection.close();
            }
        }
    }

    private List<Connection> holdAllConnections(int poolSize) throws SQLException {
        List<Connection> held = new ArrayList<>();
        for (int i = 0; i < poolSize; i++) {
            held.add(dataSource.getConnection());
        }
        return held;
    }

    private String register() throws Exception {
        String body = """
                {"vehicleId": "%s", "model": "model-a", "hwVersion": "hw-1", "region": "KR", "factory": "factory-1",
                 "currentVersion": "1.0.0"}""".formatted(VEHICLE_ID);
        String response = mockMvc.perform(post("/api/v1/vehicles/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ENROLLMENT_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.data.vehicleToken");
    }
}
