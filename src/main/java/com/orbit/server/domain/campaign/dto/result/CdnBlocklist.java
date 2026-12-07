package com.orbit.server.domain.campaign.dto.result;

import java.util.List;

/**
 * CDN Edge 가 다운로드를 막을 파일 경로 목록. (#209)
 *
 * @param version 목록을 만든 기준 시각(epoch 밀리초). 파일 등록, 캠페인 등록·변경(상태 변경과 카나리 승격) 때 오르므로 목록이 그대로여도
 *     오를 수 있다. 아무것도 없으면 0
 * @param blockedPaths 활성 캠페인이 하나도 쓰지 않는 파일의 Origin 경로. 최근 등록한 파일 순서
 */
public record CdnBlocklist(long version, List<String> blockedPaths) {}
