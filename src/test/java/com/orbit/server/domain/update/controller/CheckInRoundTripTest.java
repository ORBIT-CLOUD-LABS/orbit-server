package com.orbit.server.domain.update.controller;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.orbit.server.StatementCounter;
import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.jdbc.JdbcTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * check-in 한 번이 DB 를 몇 번 왕복하는지 고정한다. 부하 때 커넥션을 붙잡는 시간은 대부분 왕복 시간이라(#225) 왕복이 늘면 커넥션 풀 대기가 다시 생긴다.
 *
 * <p>트랜잭션 제어 문장(SET, COMMIT)은 인증 필터와 체크인이 각자 트랜잭션을 열고 커밋해야 생기므로, 테스트를 트랜잭션으로 묶지 않고 실제 요청 흐름으로
 * 센다.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CheckInRoundTripTest {

    private static final String URL = "/api/v1/vehicles/{vehicleId}/check-in";
    // application-test.yml 의 orbit.enrollment.key
    private static final String ENROLLMENT_KEY = "test-enrollment-key";
    private static final String VEHICLE_ID = "vehicle-001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ArtifactRepository artifactRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        token = register();
        registerCampaign();
    }

    // 트랜잭션 롤백에 기대지 않으므로 다른 DB 테스트에 데이터가 남지 않게 지운다.
    // 차량 하위 테이블과 캠페인 하위 테이블은 FK 의 ON DELETE CASCADE 로 함께 지워진다.
    // 커넥션이 자동 커밋 꺼진 채로 나오므로 트랜잭션 안에서 지워야 커밋된다
    @AfterEach
    void tearDown() {
        transactionTemplate.executeWithoutResult(
                status -> JdbcTestUtils.deleteFromTables(jdbcTemplate, "vehicle", "campaign", "artifact"));
    }

    @Test
    @DisplayName("#225: 대상 캠페인이 있고 위치를 보낸 check-in 한 번의 DB 왕복 수")
    void countsRoundTripsOfCheckIn() throws Exception {
        Map<String, Long> statements = StatementCounter.count(() -> mockMvc.perform(post(URL, VEHICLE_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentVersion": "1.0.0", "location": {"latitude": 37.5665, "longitude": 126.978}}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.updateTarget").value(true)));

        // SET 은 인증 필터의 읽기 전용 켜기·끄기 2회다
        assertThat(statements)
                .containsExactlyInAnyOrderEntriesOf(Map.of("SELECT", 7L, "UPDATE", 2L, "COMMIT", 2L, "SET", 2L));
    }

    private String register() throws Exception {
        String body = """
                {"vehicleId": "%s", "model": "model-a", "hwVersion": "hw-1", "region": "KR", "factory": "factory-1",
                 "currentVersion": "1.0.0"}""".formatted(VEHICLE_ID);
        String response = mockMvc.perform(post("/api/v1/vehicles/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ENROLLMENT_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.data.vehicleToken");
    }

    // 실제 시계로 판정하므로 지금을 포함하는 기간으로 등록한다
    private void registerCampaign() {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.0.1");
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        Long artifactId = artifactRepository.save(artifact).getId();
        Instant now = Instant.now();
        CampaignPeriod period = new CampaignPeriod(now.minus(Duration.ofHours(1)), now.plus(Duration.ofHours(1)));
        CampaignTarget target = new CampaignTarget("model-a", Set.of("hw-1"), Set.of("KR"), Set.of());
        campaignRepository.save(new Campaign(
                new CampaignName("campaign"),
                artifactId,
                new CampaignCondition(target, VersionRange.unbounded(), period)));
    }
}
