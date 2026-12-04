package com.orbit.server.domain.campaign.domain.rollout.selection;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

/**
 * 카나리 선정 순서를 정하는 차량의 해시 버킷. 버킷이 단계 경계({@link StageCutoffs})보다 작으면 그 단계에 포함된다. (#190)
 *
 * <p>같은 캠페인·차량이면 언제 어느 Pod 에서 계산해도 같은 값이라, 단계가 바뀌어도 포함 여부가 흔들리지 않는다. 캠페인 ID 를 함께 해시해
 * 캠페인마다 먼저 받는 차량이 달라지게 한다. 차량 ID 만 쓰면 모든 캠페인에서 같은 차량이 늘 첫 단계를 맡는다.
 *
 * @param value 버킷 값. 0 이상 {@link #SIZE} 미만
 */
public record RolloutBucket(int value) {

    /** 버킷 개수. 우선 그룹 크기에 따라 경계가 1% 단위로 떨어지지 않으므로 ppm 단위로 나눈다 */
    public static final int SIZE = 1_000_000;

    private static final String ALGORITHM = "SHA-256";

    public RolloutBucket {
        if (value < 0 || value >= SIZE) {
            throw new IllegalArgumentException("버킷 값은 0 이상 " + SIZE + " 미만이어야 합니다: " + value);
        }
    }

    /**
     * @param campaignId 캠페인 ID. null 불가
     * @param externalId 차량이 보낸 식별자. null 불가
     * @return 이 캠페인에서 차량의 버킷
     */
    // String.hashCode 는 비슷한 식별자(VIN0001, VIN0002…)끼리 값이 몰려 순서가 고르게 섞이지 않으므로 SHA-256 을 쓴다
    public static RolloutBucket of(Long campaignId, String externalId) {
        Objects.requireNonNull(campaignId, "campaignId");
        Objects.requireNonNull(externalId, "externalId");
        byte[] digest = sha256().digest((campaignId + ":" + externalId).getBytes(StandardCharsets.UTF_8));
        long hash = ByteBuffer.wrap(digest).getLong();
        return new RolloutBucket((int) Long.remainderUnsigned(hash, SIZE));
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException e) {
            // Java SE 명세가 모든 구현에 SHA-256 을 요구하므로 여기에 오면 런타임이 잘못된 것이다
            throw new IllegalStateException(ALGORITHM + " 를 지원하지 않는 런타임입니다.", e);
        }
    }
}
