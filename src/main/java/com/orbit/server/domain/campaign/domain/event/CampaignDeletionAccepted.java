package com.orbit.server.domain.campaign.domain.event;

/**
 * 관리자의 캠페인 삭제 요청을 받아들였다. 아직 지우기 전이라 같은 트랜잭션에서 캠페인과 그 결과를 읽을 수 있다. (#274)
 *
 * <p>모니터링 컨텍스트가 받아 함께 지워질 결과 수와 아직 결과를 보고하지 않은 진행 중 차량 수를 남긴다. 결과는 다른 컨텍스트의 테이블이고
 * 진행 중 차량 수는 모니터링이 세므로, 캠페인 컨텍스트가 직접 세면 컨텍스트가 순환한다.
 *
 * @param campaignId 지울 캠페인 ID
 */
public record CampaignDeletionAccepted(Long campaignId) {}
