package com.orbit.server.domain.cdn.dto.response;

import com.orbit.server.domain.cdn.dto.result.CdnPurges;
import java.util.List;

/**
 * CDN Edge 캐시 퍼지 목록 응답. (#269)
 *
 * @param lastId 다음 요청의 {@code after} 로 보낼 위치. 막 기록된 퍼지(30초 이내)는 커밋 순서가 뒤바뀌어도 놓치지 않도록 이 위치 뒤에 남아
 *     다음 응답에도 다시 담긴다. 퍼지 기록이 하나도 없으면 0
 * @param paths 캐시에서 지울 Origin 경로. Edge 는 앞 경로(/seoul 등)를 뗀 요청 경로로 캐시하므로 같은 형식이다. 이미 지운 경로가 다시 올 수
 *     있으므로 캐시에 없으면 넘어간다
 */
public record CdnPurgesResponse(long lastId, List<String> paths) {

    public static CdnPurgesResponse from(CdnPurges purges) {
        return new CdnPurgesResponse(purges.lastId(), purges.paths());
    }
}
