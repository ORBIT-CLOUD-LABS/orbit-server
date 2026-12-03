package com.orbit.server.domain.campaign.dto.request;

import com.orbit.server.domain.campaign.domain.CampaignStatus;
import jakarta.validation.constraints.NotNull;

/**
 * 캠페인 상태 변경 요청. 일시 중지({@code PAUSED})·재개({@code ACTIVE})·비활성화({@code INACTIVE})에 쓴다.
 *
 * @param status 바꿀 상태. 필수
 */
public record ChangeCampaignStatusRequest(@NotNull CampaignStatus status) {}
