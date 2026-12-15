package com.orbit.server.domain.update.dto.command;

import com.orbit.server.domain.update.domain.UpdateProgress;
import com.orbit.server.domain.update.domain.VehicleProgress;
import com.orbit.server.global.error.InvalidValueException;
import java.util.Arrays;

/**
 * 차량이 체크인에 담아 보낸 업데이트 진행 상태({@code status}, {@code campaignId}).
 *
 * <p>모르는 값 때문에 체크인 요청 전체가 거부되면 그 차량의 체크인이 계속 실패한다. 그래서 {@link ReportUpdateResultCommand} 처럼
 * 원문 그대로 받아 {@link #toProgress()} 에서 검증한다.
 *
 * @param status {@code IDLE}, {@code DOWNLOADING}, {@code INSTALLING}. 진행 상태를 보내지 않는 구버전 차량이면 null
 * @param campaignId 받거나 설치하는 중인 캠페인 ID. 업데이트 중이 아니면 null
 */
public record ReportProgressCommand(String status, Long campaignId) {

    /** 진행 상태를 보내지 않은 체크인. */
    public static final ReportProgressCommand NOT_REPORTED = new ReportProgressCommand(null, null);

    /**
     * @return 진행 상태. 보내지 않았으면 {@link VehicleProgress#UNKNOWN}
     * @throws InvalidValueException 정의하지 않은 진행 단계인 경우
     */
    public VehicleProgress toProgress() {
        if (status == null) {
            return VehicleProgress.UNKNOWN;
        }
        return new VehicleProgress(parseStage(), campaignId);
    }

    // valueOf 는 정의하지 않은 값에 IllegalArgumentException 을 던지므로 이름으로 찾아 입력 오류로 바꾼다.
    // 원문은 길이·내용을 믿을 수 없어 오류 로그에 남지 않도록 메시지에 넣지 않는다
    private UpdateProgress parseStage() {
        return Arrays.stream(UpdateProgress.values())
                .filter(stage -> stage.name().equals(status))
                .findFirst()
                .orElseThrow(() -> new InvalidValueException("업데이트 진행 상태 값이 올바르지 않습니다."));
    }
}
