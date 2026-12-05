package com.orbit.server.domain.vehicle.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.vehicle.exception.VehicleErrorCode;
import com.orbit.server.global.error.CommonErrorCode;
import com.orbit.server.global.response.SuccessCode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/** 되돌릴 수 없는 삭제라, 관리자 인증 필터부터 삭제까지 실제 요청 흐름으로 검증한다. */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class VehicleAdminControllerTest {

    private static final String URL = "/api/v1/admin/vehicles/{vehicleId}";
    // application-test.yml 의 orbit.admin.token, orbit.enrollment.key
    private static final String ADMIN_TOKEN = "test-admin-token";
    private static final String ENROLLMENT_KEY = "test-enrollment-key";
    private static final String VEHICLE_ID = "vehicle-001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("#213: 관리자가 차량을 삭제하면 200 과 data 가 null 인 공통 응답을 응답하고 차량을 지운다")
    void deletesVehicle() throws Exception {
        register();

        requestDelete("Bearer " + ADMIN_TOKEN, VEHICLE_ID)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data").value(nullValue()));

        assertThat(countVehicles()).isZero();
    }

    @Test
    @DisplayName("#213: 없는 차량이면 404 VEHICLE_NOT_FOUND 로 응답한다")
    void rejectsUnknownVehicle() throws Exception {
        requestDelete("Bearer " + ADMIN_TOKEN, VEHICLE_ID)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.code").value(VehicleErrorCode.VEHICLE_NOT_FOUND.getCode()));
    }

    @Test
    @DisplayName("#213: 식별자가 64자를 넘으면 400 INVALID_INPUT 으로 응답한다")
    void rejectsTooLongVehicleId() throws Exception {
        requestDelete("Bearer " + ADMIN_TOKEN, "a".repeat(65))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));
    }

    // 등록 키는 차량 등록에만 쓰므로 관리자 API 를 통과시키지 않는지도 본다
    @ParameterizedTest
    @ValueSource(strings = {"Bearer wrong-admin-token", "Bearer " + ENROLLMENT_KEY})
    @DisplayName("#213: 관리자 토큰이 틀리면 401 AUTHENTICATION_REQUIRED 이고 차량을 지우지 않는다")
    void rejectsNonAdmin(String authorization) throws Exception {
        register();

        requestDelete(authorization, VEHICLE_ID)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.AUTHENTICATION_REQUIRED.getCode()));

        assertThat(countVehicles()).isOne();
    }

    private ResultActions requestDelete(String authorization, String vehicleId) throws Exception {
        return mockMvc.perform(delete(URL, vehicleId).header(HttpHeaders.AUTHORIZATION, authorization));
    }

    private void register() throws Exception {
        mockMvc.perform(post("/api/v1/vehicles/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ENROLLMENT_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"vehicleId": "vehicle-001", "model": "model-a", "hwVersion": "hw-1",
                                 "region": "KR", "factory": "factory-1", "currentVersion": "1.0.0"}"""))
                .andExpect(status().isCreated());
    }

    // 테스트 트랜잭션 안이라 삭제가 커밋되지 않으므로 JdbcTemplate 으로 읽기 전에 직접 flush 한다
    private Integer countVehicles() {
        entityManager.flush();
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM vehicle WHERE external_id = ?", Integer.class, VEHICLE_ID);
    }
}
