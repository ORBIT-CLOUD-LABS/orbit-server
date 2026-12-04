package com.orbit.server.domain.campaign.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * 카나리 수동 승격 요청.
 *
 * @param fromStage 관리자가 보고 승격하려는 현재 단계. 1 부터 센다. 지금 단계와 다르면 승격하지 않는다
 */
// 화면을 보는 사이 자동 승격(#193)이나 다른 관리자가 이미 올렸으면 한 단계 더 올라가지 않도록 기대 단계를 받는다
public record PromoteRolloutRequest(@NotNull @Positive Integer fromStage) {}
