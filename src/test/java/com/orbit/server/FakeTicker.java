package com.orbit.server;

import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

/** 테스트가 기다리지 않고 Caffeine 캐시의 보관 시간을 넘기도록 직접 움직이는 시계. */
public class FakeTicker implements Ticker {

    private final AtomicLong nanos = new AtomicLong();

    @Override
    public long read() {
        return nanos.get();
    }

    /**
     * @param duration 시계를 앞으로 움직일 시간
     */
    public void advance(Duration duration) {
        nanos.addAndGet(duration.toNanos());
    }
}
