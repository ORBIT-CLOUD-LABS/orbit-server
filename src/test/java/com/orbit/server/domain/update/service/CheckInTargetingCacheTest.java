package com.orbit.server.domain.update.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.benmanes.caffeine.cache.Ticker;
import com.orbit.server.QueryCounter;
import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFixture;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.dto.command.TargetVehicleCommand;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.domain.campaign.service.CampaignStatusChangeService;
import com.orbit.server.domain.campaign.service.CampaignTargetingService;
import com.orbit.server.domain.shared.VehicleAttributes;
import com.orbit.server.domain.update.dto.command.CheckInCommand;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.domain.VehicleSpec;
import com.orbit.server.domain.vehicle.dto.command.RegisterVehicleCommand;
import com.orbit.server.domain.vehicle.service.VehicleRegistrationService;
import com.orbit.server.global.error.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/**
 * 체크인 대상 판정 캐시를 켠 채로 체크인이 DB 를 덜 왕복하고, 캠페인 변경이 캐시가 끝난 뒤 반영되는지 확인한다. (#273)
 *
 * <p>보관 시간이 지나 별도 스레드가 다시 읽는 경로는 그 스레드가 이 테스트의 커밋하지 않은 데이터를 보지 못하므로 여기서 다루지 않고
 * {@code TargetCandidateCacheTest} 가 확인한다. 여기서는 상한을 넘겨 체크인 안에서 다시 읽게 한다.
 */
@SpringBootTest(properties = {"orbit.campaign.targeting-cache.ttl=2s", "orbit.campaign.targeting-cache.max-age=10s"})
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, CheckInTargetingCacheTest.CacheClockConfig.class})
@Transactional
class CheckInTargetingCacheTest {

    private static final Instant NOW = Instant.parse("2026-10-01T12:00:00Z");
    private static final Duration MAX_AGE = Duration.ofSeconds(10);
    private static final String VEHICLE_ID = "vehicle-001";
    private static final String MODEL = "model-a";
    private static final VehicleAttributes ATTRIBUTES = new VehicleAttributes(MODEL, "hw-1", "KR", "factory-1");
    private static final int ACTIVE_CAMPAIGNS = 5;
    private static final CampaignPeriod PERIOD =
            new CampaignPeriod(NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)));

    @Autowired
    private CheckInService checkInService;

    @Autowired
    private CampaignTargetingService targetingService;

    @Autowired
    private VehicleRegistrationService registrationService;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private CampaignStatusChangeService campaignStatusChangeService;

    @Autowired
    private FakeTicker ticker;

    @Autowired
    private EntityManager em;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    // 캐시는 컨텍스트에 남으므로 앞 테스트가 롤백한 캠페인이 보이지 않도록 상한을 넘긴다
    @BeforeEach
    void setUp() {
        ticker.advance(MAX_AGE);
        registrationService.register(new RegisterVehicleCommand(
                new VehicleExternalId(VEHICLE_ID), new VehicleSpec(MODEL, "hw-1", "KR", "factory-1"), "1.0.0"));
    }

    @Test
    @DisplayName("#273: 진행 중 캠페인이 5개인 차종도 보관 중이면 체크인이 차량 조회와 상태 기록만 한다")
    void checksInWithoutReadingCampaignsWhileCached() {
        List<Long> campaignIds = registerActiveCampaigns();
        checkIn();

        long queries = countQueries(() -> assertThat(checkIn()).contains(campaignIds.getLast()));

        // 차량 조회 1 + 상태 기록 1. 캠페인·대상 컬렉션·Artifact 는 읽지 않는다
        assertThat(queries).isEqualTo(2);
    }

    @Test
    @DisplayName("#273: 일시 중지한 캠페인은 캐시가 끝나면 체크인 대상에서 빠진다")
    void excludesPausedCampaignAfterCacheEnds() {
        Long campaignId = registerCampaign("1.0.1");
        assertThat(checkIn()).contains(campaignId);

        campaignStatusChangeService.changeStatus(campaignId, CampaignStatus.PAUSED);
        assertThat(checkIn()).contains(campaignId);

        ticker.advance(MAX_AGE);
        assertThat(checkIn()).isEmpty();
    }

    @Test
    @DisplayName("#273: 비활성으로 바꾼 캠페인은 캐시가 끝나면 체크인 대상에서 빠진다")
    void excludesDeactivatedCampaignAfterCacheEnds() {
        Long campaignId = registerCampaign("1.0.1");
        assertThat(checkIn()).contains(campaignId);

        campaignStatusChangeService.changeStatus(campaignId, CampaignStatus.INACTIVE);
        ticker.advance(MAX_AGE);

        assertThat(checkIn()).isEmpty();
    }

    @Test
    @DisplayName("#273: 캐시 때문에 체크인이 아직 대상이라고 해도 일시 중지한 캠페인의 매니페스트는 내주지 않는다")
    void rejectsManifestOfPausedCampaignWhileCached() {
        Long campaignId = registerCampaign("1.0.1");
        assertThat(checkIn()).contains(campaignId);
        campaignStatusChangeService.changeStatus(campaignId, CampaignStatus.PAUSED);
        assertThat(checkIn()).contains(campaignId);

        assertThatThrownBy(() -> targetingService.getTargetArtifact(
                        campaignId, new TargetVehicleCommand(VEHICLE_ID, ATTRIBUTES, "1.0.0"), NOW))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", CampaignErrorCode.CAMPAIGN_PAUSED);
    }

    @Test
    @DisplayName("#273: 보관한 값으로도 적용 기간은 체크인 시각으로 다시 판정한다")
    void judgesPeriodAtCheckInTimeWhileCached() {
        Long campaignId = registerCampaign("1.0.1");

        assertThat(targetingService.findTargetCampaignId(targetVehicle(), PERIOD.endAt()))
                .isEmpty();
        assertThat(targetingService.findTargetCampaignId(targetVehicle(), NOW)).contains(campaignId);
    }

    private Optional<Long> checkIn() {
        return checkInService.checkIn(new CheckInCommand(VEHICLE_ID, "1.0.0")).targetCampaignId();
    }

    private static TargetVehicleCommand targetVehicle() {
        return new TargetVehicleCommand(VEHICLE_ID, ATTRIBUTES, "1.0.0");
    }

    private long countQueries(Runnable action) {
        em.flush();
        em.clear();
        return new QueryCounter(entityManagerFactory).count(action);
    }

    // 목표 버전이 1.0.1 부터 차례로 높아지므로 마지막 캠페인이 대상으로 뽑힌다
    private List<Long> registerActiveCampaigns() {
        return IntStream.rangeClosed(1, ACTIVE_CAMPAIGNS)
                .mapToObj(patch -> registerCampaign("1.0." + patch))
                .toList();
    }

    private Long registerCampaign(String targetVersion) {
        Artifact artifact = ArtifactFixture.of(MODEL, targetVersion);
        em.persist(artifact);
        CampaignTarget target = new CampaignTarget(MODEL, Set.of("hw-1"), Set.of("KR"), Set.of("factory-1"));
        Long campaignId = campaignRepository
                .save(new Campaign(
                        new CampaignName("campaign"),
                        artifact.getId(),
                        new CampaignCondition(target, VersionRange.unbounded(), PERIOD)))
                .getId();
        em.flush();
        em.clear();
        return campaignId;
    }

    /** 테스트가 기다리지 않고 캐시 보관 시간을 넘기도록 직접 움직이는 시계. */
    static class FakeTicker implements Ticker {

        private final AtomicLong nanos = new AtomicLong();

        @Override
        public long read() {
            return nanos.get();
        }

        void advance(Duration duration) {
            nanos.addAndGet(duration.toNanos());
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class CacheClockConfig {

        @Bean
        @Primary
        FakeTicker fakeTicker() {
            return new FakeTicker();
        }

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
