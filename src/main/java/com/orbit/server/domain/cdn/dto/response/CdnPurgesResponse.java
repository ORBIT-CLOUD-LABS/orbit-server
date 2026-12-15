package com.orbit.server.domain.cdn.dto.response;

import com.orbit.server.domain.cdn.dto.result.CdnPurges;
import java.util.List;

/**
 * CDN Edge 캐시 퍼지 목록 응답. (#269)
 *
 * @param lastId 이번 응답까지 받은 위치. 다음 요청의 {@code after} 로 보낸다. 퍼지 기록이 하나도 없으면 0
 * @param paths 캐시에서 지울 Origin 경로. Edge 는 앞 경로(/seoul 등)를 뗀 요청 경로로 캐시하므로 같은 형식이다
 */
public record CdnPurgesResponse(long lastId, List<String> paths) {

    public static CdnPurgesResponse from(CdnPurges purges) {
        return new CdnPurgesResponse(purges.lastId(), purges.paths());
    }
}
