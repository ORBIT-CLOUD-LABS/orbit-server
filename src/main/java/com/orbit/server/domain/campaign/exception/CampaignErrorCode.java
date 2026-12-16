package com.orbit.server.domain.campaign.exception;

import com.orbit.server.global.error.ErrorCode;
import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * 캠페인 등록·상태 변경과 매니페스트 발급 중 발생하는 오류. (CAMPAIGN-REQ-001 / CAMPAIGN-POL-001, MANIFEST-REQ-001 /
 * MANIFEST-POL-001)
 *
 * <p>HTTP 상태에 의존하므로 Spring 에 의존하지 않는 domain 이 아닌 exception 에 둔다.
 */
@Getter
public enum CampaignErrorCode implements ErrorCode {
    // 일시 중지한 캠페인도 재개하면 다시 활성이 되므로 중복으로 본다. 코드 이름은 API 호환을 위해 그대로 둔다
    ACTIVE_CAMPAIGN_EXISTS(HttpStatus.CONFLICT, "같은 대상 조건과 목표 버전의 활성·일시 중지 캠페인이 이미 있습니다."),
    CAMPAIGN_NOT_FOUND(HttpStatus.NOT_FOUND, "캠페인이 없습니다."),
    // 요청 값이 아니라 캠페인의 지금 상태 때문에 거부하는 것이라 입력 오류(400)가 아닌 충돌로 본다
    CAMPAIGN_STATUS_NOT_CHANGEABLE(HttpStatus.CONFLICT, "비활성 캠페인은 다시 활성·일시 중지로 바꿀 수 없습니다."),
    // 캠페인은 있지만 지금은 배포하지 않는 상태라 없는 캠페인(404)과 구분한다
    CAMPAIGN_INACTIVE(HttpStatus.GONE, "비활성이거나 적용 기간이 아닌 캠페인입니다."),
    // 끝난 것이 아니라 잠시 멈춘 것이라 410 CAMPAIGN_INACTIVE 와 구분한다. 차량은 체크인으로 돌아가 재개를 기다린다
    CAMPAIGN_PAUSED(HttpStatus.CONFLICT, "일시 중지한 캠페인입니다."),
    NOT_UPDATE_TARGET(HttpStatus.CONFLICT, "이 차량은 캠페인의 업데이트 대상이 아닙니다."),
    // 아래는 요청 값이 아니라 캠페인의 지금 상태 때문에 거부하는 것이라 충돌(409)로 본다 (#191)
    ROLLOUT_NOT_CONFIGURED(HttpStatus.CONFLICT, "카나리 정책이 없는 캠페인입니다."),
    CAMPAIGN_NOT_PROMOTABLE(HttpStatus.CONFLICT, "활성이고 적용 기간 안인 캠페인만 승격할 수 있습니다."),
    // 관리자가 본 단계와 지금 단계가 다르다. 그 사이 다른 승격이 반영됐으므로 한 단계 더 올리지 않는다
    ROLLOUT_STAGE_CHANGED(HttpStatus.CONFLICT, "카나리 단계가 이미 바뀌었습니다. 현재 단계를 다시 확인하세요."),
    ROLLOUT_LAST_STAGE(HttpStatus.CONFLICT, "카나리 마지막 단계라 승격할 수 없습니다."),
    ROLLOUT_POLICY_NOT_CHANGEABLE(HttpStatus.CONFLICT, "비활성 캠페인의 카나리 정책은 바꿀 수 없습니다."),
    // 진행 중에 지우면 설치 중이던 차량의 결과가 버려지고 이미 기록된 결과도 함께 지워진다. 비활성으로 끝낸 뒤 지우게 한다 (#274)
    CAMPAIGN_IN_PROGRESS(HttpStatus.CONFLICT, "진행 중(활성·일시 중지)인 캠페인은 삭제할 수 없습니다. 비활성으로 바꾼 뒤 삭제하세요.");

    private final HttpStatus status;
    private final String message;

    CampaignErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }
}
