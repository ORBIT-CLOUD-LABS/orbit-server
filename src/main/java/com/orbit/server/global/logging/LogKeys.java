package com.orbit.server.global.logging;

/**
 * 로그에 key-value 로 남기는 필드의 이름. JSON(ECS) 로그에서는 이 이름의 최상위 필드로 나가 Kibana 에서 필드로 검색된다.
 *
 * <p>Fluent Bit 이 이 이름으로 필드를 찾아 {@code parsed.server.*} 로 옮기므로(orbit-gitops) 이름을 바꾸거나 더하면 그쪽 매핑도 함께
 * 바꾼다. {@link RequestLogContextFilter} 의 MDC 키와 겹치면 JSON 키가 중복되므로 다른 이름을 쓴다.
 */
public final class LogKeys {

    public static final String VEHICLE_ID = "vehicleId";
    public static final String CAMPAIGN_ID = "campaignId";
    public static final String ARTIFACT_ID = "artifactId";
    public static final String EDGE_ID = "edgeId";
    public static final String FAILURE_REASON = "failureReason";
    public static final String FAILURE_DETAIL = "failureDetail";

    private LogKeys() {}
}
