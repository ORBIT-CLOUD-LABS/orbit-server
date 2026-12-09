package com.orbit.server;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** springdoc 을 켠 상태에서 API 별 성공 상태와 오류 코드가 실제 컨트롤러·서비스 동작대로 문서에 표시되는지 확인한다. */
@SpringBootTest(properties = "springdoc.api-docs.enabled=true")
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiResponseDocsTest {

    private static final String API_DOCS_URL = "/v3/api-docs";
    // springdoc 은 ApiResponse<CheckInResponse> 를 ApiResponseCheckInResponse 스키마로 등록한다
    private static final String API_RESPONSE_SCHEMA_PREFIX = "#/components/schemas/ApiResponse";

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest
    @CsvSource({
        "/api/v1/admin/artifacts, post, ApiResponseArtifactRegistrationResponse",
        "/api/v1/admin/campaigns, post, ApiResponseCampaignRegistrationResponse"
    })
    @DisplayName("등록 API 는 성공 응답을 200 이 아닌 201 로 표시한다")
    void showsCreatedForRegistration(String path, String method, String schema) throws Exception {
        String responses = "$.paths['%s'].%s.responses".formatted(path, method);
        mockMvc.perform(get(API_DOCS_URL))
                .andExpect(jsonPath(responses + "['201'].content['application/json'].schema.$ref")
                        .value("#/components/schemas/" + schema))
                .andExpect(jsonPath(responses + "['200']").doesNotExist());
    }

    @Test
    // docs/spring-java/api.md 의 "204 는 쓰지 않는다" 규칙을 API 마다 따로 검사하지 않도록 모든 API 에 한 번에 건다.
    // 200 응답이 ApiResponse 스키마인지는 wrapsEveryJsonSuccessResponse 가 확인한다
    @DisplayName("본문 없는 204 로 응답하는 API 가 없고, 삭제 API 는 성공 응답을 200 으로 표시한다")
    void showsOkInsteadOfNoContent() throws Exception {
        String deletions = "$.paths.*.delete.responses";
        mockMvc.perform(get(API_DOCS_URL))
                .andExpect(jsonPath("$.paths.*.*.responses['204']").isEmpty())
                .andExpect(jsonPath(deletions).isNotEmpty())
                .andExpect(jsonPath(deletions).value(everyItem(hasKey("200"))));
    }

    @Test
    @DisplayName("차량 등록은 처음 등록 201 과 재등록 200 을 모두 표시한다")
    void showsCreatedAndOkForVehicleRegistration() throws Exception {
        String responses = "$.paths['/api/v1/vehicles/register'].post.responses";
        String schema = "#/components/schemas/ApiResponseVehicleRegistrationResponse";
        mockMvc.perform(get(API_DOCS_URL))
                .andExpect(jsonPath(responses + "['201'].content['application/json'].schema.$ref")
                        .value(schema))
                .andExpect(jsonPath(responses + "['200'].content['application/json'].schema.$ref")
                        .value(schema));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "/api/v1/admin/artifacts | post | 409 | ARTIFACT_VERSION_EXISTS",
                "/api/v1/admin/artifacts | post | 413 | CONTENT_TOO_LARGE",
                "/api/v1/admin/artifacts | post | 422 | HASH_MISMATCH, SIGNATURE_INVALID",
                "/api/v1/admin/artifacts | post | 502 | ORIGIN_UPLOAD_FAILED",
                "/api/v1/admin/artifacts/{artifactId} | get | 404 | ARTIFACT_NOT_FOUND",
                "/api/v1/admin/artifacts/{artifactId}/revoke | post | 404 | ARTIFACT_NOT_FOUND",
                "/api/v1/admin/campaigns | post | 404 | ARTIFACT_NOT_FOUND",
                "/api/v1/admin/campaigns | post | 409 | ACTIVE_CAMPAIGN_EXISTS, ARTIFACT_REVOKED",
                "/api/v1/admin/campaigns/{campaignId} | patch | 404 | CAMPAIGN_NOT_FOUND",
                "/api/v1/admin/campaigns/{campaignId} | patch | 409 | CAMPAIGN_STATUS_NOT_CHANGEABLE",
                "/api/v1/admin/campaigns/{campaignId}/stats | get | 404 | CAMPAIGN_NOT_FOUND",
                "/api/v1/vehicles/{vehicleId}/check-in | post | 403 | VEHICLE_MISMATCH",
                "/api/v1/vehicles/{vehicleId}/campaigns/{campaignId}/manifest | get | 403 | VEHICLE_MISMATCH",
                "/api/v1/vehicles/{vehicleId}/campaigns/{campaignId}/manifest | get | 404 | CAMPAIGN_NOT_FOUND",
                "/api/v1/vehicles/{vehicleId}/campaigns/{campaignId}/manifest | get | 409 | NOT_UPDATE_TARGET, CAMPAIGN_PAUSED",
                "/api/v1/vehicles/{vehicleId}/campaigns/{campaignId}/manifest | get | 410 | CAMPAIGN_INACTIVE",
                "/api/v1/admin/vehicles/{vehicleId} | delete | 404 | VEHICLE_NOT_FOUND",
                "/api/v1/admin/artifacts/{artifactId} | delete | 404 | ARTIFACT_NOT_FOUND",
                "/api/v1/admin/artifacts/{artifactId} | delete | 409 | ARTIFACT_IN_USE",
                "/api/v1/admin/campaigns/{campaignId} | delete | 404 | CAMPAIGN_NOT_FOUND"
            })
    @DisplayName("API 별 오류 코드를 HTTP 상태별 응답으로 표시한다")
    void showsApiErrorCodes(String path, String method, String status, String codes) throws Exception {
        mockMvc.perform(get(API_DOCS_URL))
                .andExpect(jsonPath("$.paths['%s'].%s.responses['%s'].description", path, method, status)
                        .value(codes));
    }

    // 성공 응답을 ApiResponse 로 감싸는 일은 컨트롤러마다 직접 하므로, 빠뜨린 API 가 있으면 여기서 실패시킨다.
    // SSE 처럼 JSON 이 아닌 응답은 application/json 내용이 없어 검사 대상에서 빠진다
    @Test
    @DisplayName("JSON 성공 응답(200, 201)은 모두 공통 응답 형식 ApiResponse 스키마를 쓴다")
    void wrapsEveryJsonSuccessResponse() throws Exception {
        String schemas = "$.paths.*.*.responses['200','201'].content['application/json'].schema";
        mockMvc.perform(get(API_DOCS_URL))
                .andExpect(jsonPath(schemas).isNotEmpty())
                .andExpect(jsonPath(schemas)
                        .value(everyItem(hasEntry(equalTo("$ref"), startsWith(API_RESPONSE_SCHEMA_PREFIX)))));
    }
}
