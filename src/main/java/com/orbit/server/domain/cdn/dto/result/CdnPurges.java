package com.orbit.server.domain.cdn.dto.result;

import java.util.List;

/**
 * Edge 가 받아 갈 퍼지 목록. (#269)
 *
 * @param lastId 다음 요청에 {@code after} 로 보낼 위치. 막 기록된 퍼지 앞에서 멈추므로 그 경로는 다음 요청에도 다시 담긴다. 기록이 없으면 0
 * @param paths 캐시에서 지울 Origin 경로. 기록한 순서이고 같은 경로는 한 번만 담는다
 */
public record CdnPurges(long lastId, List<String> paths) {}
