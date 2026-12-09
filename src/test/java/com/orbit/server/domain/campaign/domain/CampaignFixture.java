package com.orbit.server.domain.campaign.domain;

/**
 * 대상 조건이 아니라 캠페인이 있다는 사실·적용 기간·카나리 정책이 중요한 테스트에서 쓰는 캠페인. 대상은 차종 {@code model-a} 차량 전체이고
 * 현재 버전 제한이 없다.
 *
 * <p>HW 버전·지역·생산 공장이나 버전 범위로 대상을 가르는 테스트는 이 픽스처를 쓰지 않고 조건을 직접 적는다.
 */
public final class CampaignFixture {

    private CampaignFixture() {}

    /**
     * @param period 적용 기간
     * @return 차종 {@code model-a} 전체·현재 버전 제한 없음·주어진 적용 기간의 조건
     */
    public static CampaignCondition condition(CampaignPeriod period) {
        return new CampaignCondition(new CampaignTarget("model-a", null, null, null), VersionRange.unbounded(), period);
    }

    /**
     * @param artifactId 배포할 Artifact ID
     * @param period 적용 기간
     * @return 이름 {@code campaign}·{@link #condition(CampaignPeriod)} 조건의 카나리 정책 없는 캠페인
     */
    public static Campaign campaign(Long artifactId, CampaignPeriod period) {
        return new Campaign(new CampaignName("campaign"), artifactId, condition(period));
    }
}
