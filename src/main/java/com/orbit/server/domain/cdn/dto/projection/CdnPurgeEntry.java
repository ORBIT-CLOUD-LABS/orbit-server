package com.orbit.server.domain.cdn.dto.projection;

import java.time.Instant;

/**
 * Edge 에 내려줄 퍼지 기록 하나. 목록에 필요한 컬럼만 읽는다. (#269)
 *
 * @param id 기록 ID. Edge 가 어디까지 받았는지 가리키는 위치
 * @param path 캐시에서 지울 Origin 경로
 * @param requestedAt 퍼지를 기록한 시각. 위치를 이 기록 뒤로 옮겨도 되는지 판단하는 데 쓴다
 */
public record CdnPurgeEntry(Long id, String path, Instant requestedAt) {}
