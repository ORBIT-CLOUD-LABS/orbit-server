package com.orbit.server.global.crypto;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * SHA-256 {@link MessageDigest} 를 만든다.
 *
 * <p>{@link MessageDigest} 는 스레드 안전하지 않고 계산 중 상태를 가지므로 공유하지 않고 쓸 때마다 새로 만든다.
 */
public final class Sha256 {

    private static final String ALGORITHM = "SHA-256";

    private Sha256() {}

    /**
     * 새 SHA-256 {@link MessageDigest} 를 만든다.
     *
     * @return 새 SHA-256 다이제스트. 호출할 때마다 다른 인스턴스다
     * @throws IllegalStateException 실행 환경이 SHA-256 을 지원하지 않는 경우
     */
    public static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException e) {
            // Java SE 명세가 모든 구현에 SHA-256 을 요구하므로 여기에 오면 실행 환경이 잘못된 것이다
            throw new IllegalStateException(ALGORITHM + " 을 지원하지 않는 실행 환경입니다.", e);
        }
    }
}
