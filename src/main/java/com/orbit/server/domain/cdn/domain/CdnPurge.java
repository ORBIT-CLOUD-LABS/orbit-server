package com.orbit.server.domain.cdn.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * CDN Edge 캐시에서 지울 Origin 경로 하나. (#269)
 *
 * <p>Edge Pod 의 캐시는 Pod 마다 따로 있고 서버가 Pod 를 직접 부를 수 없어, 기록을 쌓아 두면 각 Pod 가 받아 가 자기 캐시에서 지운다. 기록은
 * 바꾸지 않고, 오래되면 지운다.
 */
@Entity
@Table(name = "cdn_purge")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CdnPurge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "path")
    private String path;

    @Column(name = "requested_at")
    private Instant requestedAt;

    /**
     * @param path 캐시에서 지울 Origin 경로
     * @param requestedAt 퍼지를 기록한 시각
     */
    public CdnPurge(String path, Instant requestedAt) {
        this.path = path;
        this.requestedAt = requestedAt;
    }
}
