package com.orbit.server.domain.update.service;

import com.orbit.server.domain.campaign.service.CampaignTargetingService;
import com.orbit.server.domain.update.domain.UpdateFailure;
import com.orbit.server.domain.update.domain.UpdateOutcome;
import com.orbit.server.domain.update.dto.command.ReportUpdateResultCommand;
import com.orbit.server.domain.update.repository.UpdateResultRepository;
import com.orbit.server.domain.update.repository.VehicleEventRepository;
import com.orbit.server.domain.update.service.UpdateResultMetrics.DropReason;
import com.orbit.server.global.error.InvalidValueException;
import com.orbit.server.global.logging.LogKeys;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 차량이 체크인으로 보고한 업데이트 결과를 기록한다. 같은 결과가 다시 와도 결과는 같다. (UPDATE-REQ-001 / UPDATE-POL-001)
 *
 * <p>다른 컨텍스트인 캠페인은 {@link CampaignTargetingService} 로만 확인한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UpdateResultService {

    // Go 오류 메시지는 URL 을 따옴표로 감싸므로 공백·따옴표 앞까지를 쿼리 문자열로 본다
    private static final Pattern QUERY_STRING = Pattern.compile("\\?[^\\s\"']+");

    private final CampaignTargetingService campaignTargetingService;
    private final UpdateResultRepository updateResultRepository;
    private final VehicleEventRepository vehicleEventRepository;
    private final UpdateResultMetrics updateResultMetrics;

    /**
     * 보고 검증 → 캠페인 확인 → 결과·시도 이력 기록 순서로 처리한다.
     *
     * <p>형식이 틀린 보고와 없는 캠페인의 결과는 기록하지 않고 버린다. 차량은 체크인이 성공할 때까지 같은 결과를 다시 보내므로, 오류로
     * 응답하면 그 차량의 체크인이 계속 실패한다. 대신 버린 보고는 사유별로 세어 메트릭으로 내보낸다.
     *
     * @param vehicleId 결과를 보고한 차량 ID
     * @param report 차량이 보낸 업데이트 결과
     */
    @Transactional
    public void record(Long vehicleId, ReportUpdateResultCommand report) {
        Optional<UpdateOutcome> outcome = validate(vehicleId, report);
        if (outcome.isEmpty() || !campaignExists(vehicleId, report)) {
            return;
        }
        // 결과는 차량·캠페인당 하나를 덮어쓰므로, 재시도 전 실패도 남도록 시도 이력을 같은 트랜잭션에서 함께 기록한다
        UpdateOutcome recorded = outcome.get();
        updateResultRepository.record(vehicleId, report.campaignId(), recorded);
        vehicleEventRepository.record(vehicleId, report.campaignId(), recorded);
        countAfterCommit(() -> updateResultMetrics.count(recorded));
        logRecorded(vehicleId, report.campaignId(), recorded);
    }

    // 바깥 트랜잭션에 참여하므로 이 기록 뒤에 롤백될 수 있다. 롤백되면 체크인이 실패해 차량이 같은 결과를 다시 보내므로, 그 시점에 세면
    // 같은 결과가 두 번 잡힌다. 버린 보고도 같은 이유로 커밋된 체크인의 것만 센다
    private void countAfterCommit(Runnable count) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                count.run();
            }
        });
    }

    // 실패 상세는 차량이 보낸 문자열을 길이만 검증했으므로 메시지에 넣지 않는다. 텍스트 로그에서는 줄바꿈으로 로그 줄을 위조할 수 있지만,
    // key-value 는 JSON(ECS) 로그에서 JSON 문자열로 이스케이프되므로 필드로만 남긴다.
    // 상세에는 서명된 다운로드 URL 이 들어갈 수 있고 만료 전에는 그 URL 로 펌웨어를 받을 수 있으므로 쿼리 문자열을 가린다
    private void logRecorded(Long vehicleId, Long campaignId, UpdateOutcome outcome) {
        UpdateFailure failure = outcome.failure();
        LoggingEventBuilder event =
                log.atInfo().addKeyValue(LogKeys.VEHICLE_ID, vehicleId).addKeyValue(LogKeys.CAMPAIGN_ID, campaignId);
        if (failure != null) {
            event = event.addKeyValue(LogKeys.FAILURE_REASON, failure.reason().name());
            if (failure.detail() != null) {
                event = event.addKeyValue(LogKeys.FAILURE_DETAIL, maskQueryStrings(failure.detail()));
            }
        }
        event.log(
                "업데이트 결과를 기록했습니다: vehicleId={}, campaignId={}, status={}, failureReason={}",
                vehicleId,
                campaignId,
                outcome.status(),
                failure == null ? null : failure.reason());
    }

    private static String maskQueryStrings(String detail) {
        return QUERY_STRING.matcher(detail).replaceAll("?****");
    }

    // 형식이 틀린 보고는 차량 쪽 버그이므로 ERROR 로 남겨 드러낸다. 차량이 보낸 원문은 길이·내용을 검증하지 못했으므로 남기지 않는다.
    // 메시지에는 틀린 항목만 담기지만 cause(날짜 파싱 오류 등)의 메시지에는 원문이 들어가므로 스택트레이스는 남기지 않는다
    private Optional<UpdateOutcome> validate(Long vehicleId, ReportUpdateResultCommand report) {
        try {
            return Optional.of(report.toOutcome());
        } catch (InvalidValueException e) {
            log.atError()
                    .addKeyValue(LogKeys.VEHICLE_ID, vehicleId)
                    .addKeyValue(LogKeys.CAMPAIGN_ID, report.campaignId())
                    .log(
                            "형식이 틀린 업데이트 결과를 버립니다: vehicleId={}, campaignId={}, reason={}",
                            vehicleId,
                            report.campaignId(),
                            e.getMessage());
            countAfterCommit(() -> updateResultMetrics.countDropped(DropReason.INVALID_REPORT));
            return Optional.empty();
        }
    }

    private boolean campaignExists(Long vehicleId, ReportUpdateResultCommand report) {
        if (campaignTargetingService.exists(report.campaignId())) {
            return true;
        }
        log.atWarn()
                .addKeyValue(LogKeys.VEHICLE_ID, vehicleId)
                .addKeyValue(LogKeys.CAMPAIGN_ID, report.campaignId())
                .log(
                        "없는 캠페인의 업데이트 결과를 버립니다: vehicleId={}, campaignId={}, result={}",
                        vehicleId,
                        report.campaignId(),
                        report.result());
        countAfterCommit(() -> updateResultMetrics.countDropped(DropReason.CAMPAIGN_NOT_FOUND));
        return false;
    }
}
