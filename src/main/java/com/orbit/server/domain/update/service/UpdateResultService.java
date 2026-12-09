package com.orbit.server.domain.update.service;

import com.orbit.server.domain.campaign.service.CampaignTargetingService;
import com.orbit.server.domain.update.domain.UpdateOutcome;
import com.orbit.server.domain.update.dto.command.ReportUpdateResultCommand;
import com.orbit.server.domain.update.repository.UpdateResultRepository;
import com.orbit.server.domain.update.repository.VehicleEventRepository;
import com.orbit.server.global.error.InvalidValueException;
import com.orbit.server.global.logging.LogKeys;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 차량이 체크인으로 보고한 업데이트 결과를 기록한다. 같은 결과가 다시 와도 결과는 같다. (UPDATE-REQ-001 / UPDATE-POL-001)
 *
 * <p>다른 컨텍스트인 캠페인은 {@link CampaignTargetingService} 로만 확인한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UpdateResultService {

    private final CampaignTargetingService campaignTargetingService;
    private final UpdateResultRepository updateResultRepository;
    private final VehicleEventRepository vehicleEventRepository;

    /**
     * 보고 검증 → 캠페인 확인 → 결과·시도 이력 기록 순서로 처리한다.
     *
     * <p>형식이 틀린 보고와 없는 캠페인의 결과는 기록하지 않고 버린다. 차량은 체크인이 성공할 때까지 같은 결과를 다시 보내므로, 오류로
     * 응답하면 그 차량의 체크인이 계속 실패한다.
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
        logRecorded(vehicleId, report.campaignId(), recorded);
    }

    // 실패 상세·다운로드 Edge 는 차량이 보낸 문자열을 길이만 검증해 줄바꿈으로 로그를 위조할 수 있으므로 남기지 않고,
    // 정해진 값인 결과와 실패 사유만 남긴다
    private void logRecorded(Long vehicleId, Long campaignId, UpdateOutcome outcome) {
        LoggingEventBuilder event =
                log.atInfo().addKeyValue(LogKeys.VEHICLE_ID, vehicleId).addKeyValue(LogKeys.CAMPAIGN_ID, campaignId);
        if (outcome.failure() != null) {
            event = event.addKeyValue(
                    LogKeys.FAILURE_REASON, outcome.failure().reason().name());
        }
        event.log(
                "업데이트 결과를 기록했습니다: vehicleId={}, campaignId={}, status={}, failureReason={}",
                vehicleId,
                campaignId,
                outcome.status(),
                outcome.failure() == null ? null : outcome.failure().reason());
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
        return false;
    }
}
