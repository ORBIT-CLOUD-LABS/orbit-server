package com.orbit.server.domain.campaign.controller;

import com.orbit.server.domain.campaign.dto.response.CdnBlocklistResponse;
import com.orbit.server.domain.campaign.service.CdnBlocklistService;
import com.orbit.server.global.openapi.ApiTags;
import com.orbit.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** [Phase2] CDN Edge 전용 내부 API. Edge 토큰({@code X-Cdn-Token}) 인증은 SecurityConfig 가 경로 단위로 적용한다. */
@Tag(name = ApiTags.INTERNAL_CDN_EDGE)
@RestController
@RequestMapping("/api/v1/internal/cdn")
@RequiredArgsConstructor
public class CdnBlocklistController {

    private final CdnBlocklistService cdnBlocklistService;

    /**
     * 다운로드를 막을 파일 경로를 조회한다. 각 Edge Pod 가 5초마다 불러 공유 메모리에 담아 두고, 목록에 있는 경로의 다운로드를 410 으로
     * 막는다. (#209)
     *
     * @return 200 과 차단 경로·목록 version. 막을 파일이 없으면 빈 목록
     */
    @GetMapping("/blocklist")
    public ApiResponse<CdnBlocklistResponse> getBlocklist() {
        return ApiResponse.success(CdnBlocklistResponse.from(cdnBlocklistService.getBlocklist()));
    }
}
