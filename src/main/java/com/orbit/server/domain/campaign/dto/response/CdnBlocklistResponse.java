package com.orbit.server.domain.campaign.dto.response;

import com.orbit.server.domain.campaign.dto.result.CdnBlocklist;
import java.util.List;

/**
 * CDN Edge 다운로드 차단 목록 응답. (#209, api-spec §4.8)
 *
 * @param version 목록이 바뀌면 오르는 값(목록이 그대로여도 오를 수 있다). Edge 가 로그에 남겨 Pod 마다 같은 목록을 받았는지 본다
 * @param blockedPaths 다운로드를 막을 Origin 경로. Edge 는 앞 경로(/seoul 등)를 뗀 요청 경로와 비교한다
 */
public record CdnBlocklistResponse(long version, List<String> blockedPaths) {

    public static CdnBlocklistResponse from(CdnBlocklist blocklist) {
        return new CdnBlocklistResponse(blocklist.version(), blocklist.blockedPaths());
    }
}
