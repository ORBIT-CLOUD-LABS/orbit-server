package com.orbit.server.global.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class Sha256Test {

    @Test
    @DisplayName("SHA-256 해시를 계산한다")
    void computesSha256() {
        byte[] digest = Sha256.newDigest().digest("abc".getBytes(StandardCharsets.US_ASCII));

        // FIPS 180-2 의 "abc" 테스트 벡터
        assertThat(HexFormat.of().formatHex(digest))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    @DisplayName("호출할 때마다 새 인스턴스를 만든다")
    void returnsNewInstanceEachCall() {
        assertThat(Sha256.newDigest()).isNotSameAs(Sha256.newDigest());
    }
}
