package com.orbit.server.domain.cdn.dto.projection;

/**
 * Edge 에 내려줄 퍼지 기록 하나. 목록에 필요한 컬럼만 읽는다. (#269)
 *
 * @param id 기록 ID. Edge 가 어디까지 받았는지 가리키는 위치
 * @param path 캐시에서 지울 Origin 경로
 */
public record CdnPurgeEntry(Long id, String path) {}
