package com.orbit.server.domain.update.dto.command;

import com.orbit.server.domain.update.domain.UpdateProgress;
import com.orbit.server.domain.update.domain.VehicleProgress;
import java.util.Arrays;
import java.util.Optional;

/**
 * 차량이 체크인에 담아 보낸 업데이트 진행 상태({@code status}, {@code campaignId}).
 *
 * <p>모르는 값 때문에 체크인 요청 전체가 거부되면 그 차량의 체크인이 계속 실패한다. 그래서 원문 그대로 받아 {@link #toProgress()} 에서
 * 진행 상태로 바꾼다. 모르는 값은 오류가 아니라 알 수 없음으로 기록할 값이므로 예외를 던지지 않는다.
 *
 * @param status {@code IDLE}, {@code DOWNLOADING}, {@code INSTALLING}. 진행 상태를 보내지 않는 구버전 차량이면 null
 * @param campaignId 받거나 설치하는 중인 캠페인 ID. 업데이트 중이 아니면 null
 */
public record ReportProgressCommand(String status, Long campaignId) {

    /** 진행 상태를 보내지 않은 체크인. */
    public static final ReportProgressCommand NOT_REPORTED = new ReportProgressCommand(null, null);

    /**
     * @return 진행 상태. 보내지 않았으면 {@link VehicleProgress#UNKNOWN}, 정의하지 않은 진행 단계를 보냈으면 빈 값
     */
    public Optional<VehicleProgress> toProgress() {
        if (status == null) {
            return Optional.of(VehicleProgress.UNKNOWN);
        }
        return findStage().map(stage -> new VehicleProgress(stage, campaignId));
    }

    // valueOf 는 정의하지 않은 값에 IllegalArgumentException 을 던지므로 이름으로 찾는다
    private Optional<UpdateProgress> findStage() {
        return Arrays.stream(UpdateProgress.values())
                .filter(stage -> stage.name().equals(status))
                .findFirst();
    }
}
