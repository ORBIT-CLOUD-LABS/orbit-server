package com.orbit.server.domain.campaign.dto.result;

import java.util.List;

/**
 * CDN Edge 가 다운로드를 막을 파일 경로 목록. (#209)
 *
 * @param version 목록을 만든 기준 시각(epoch 밀리초). 파일이 등록되거나 캠페인이 등록·상태 변경되면 오른다. 아무것도 없으면 0
 * @param blockedPaths 활성 캠페인이 하나도 쓰지 않는 파일의 Origin 경로. 최근 등록한 파일 순서
 */
public record CdnBlocklist(long version, List<String> blockedPaths) {}
