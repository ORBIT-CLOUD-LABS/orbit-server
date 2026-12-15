package com.orbit.server.domain.cdn.controller;

import com.orbit.server.domain.cdn.dto.response.CdnPurgesResponse;
import com.orbit.server.domain.cdn.service.CdnPurgeService;
import com.orbit.server.global.openapi.ApiTags;
import com.orbit.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** [Phase2] CDN Edge 전용 내부 API. Edge 토큰({@code X-Cdn-Token}) 인증은 SecurityConfig 가 경로 단위로 적용한다. */
@Tag(name = ApiTags.INTERNAL_CDN_EDGE)
@RestController
@RequestMapping("/api/v1/internal/cdn")
@RequiredArgsConstructor
public class CdnPurgeController {

    private final CdnPurgeService cdnPurgeService;

    /**
     * 캐시에서 지울 파일 경로를 조회한다. 각 Edge Pod 가 5초마다 불러 받은 경로의 캐시 파일을 자기 캐시에서 지운다. (#269)
     *
     * @param after 마지막으로 받은 응답의 {@code lastId}. 0 이상. 없으면 경로는 비우고 최신 {@code lastId} 만 준다
     * @return 200 과 {@code after} 뒤에 기록된 경로·이번 응답까지의 위치. 지울 경로가 없으면 빈 목록
     */
    @GetMapping("/purges")
    public ApiResponse<CdnPurgesResponse> getPurges(@RequestParam(required = false) @PositiveOrZero Long after) {
        return ApiResponse.success(CdnPurgesResponse.from(cdnPurgeService.getPurges(after)));
    }
}
