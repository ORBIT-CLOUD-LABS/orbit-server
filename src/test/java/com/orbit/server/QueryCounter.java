package com.orbit.server;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

/**
 * 동작 하나가 DB 에 보낸 SQL 수를 센다. N+1 이 다시 생기지 않는지 테스트에서 확인할 때 쓴다.
 *
 * <p>테스트 프로필의 {@code hibernate.generate_statistics} 가 켜져 있어야 한다. 통계는 SessionFactory 전체에 쌓이므로 테스트를 병렬로
 * 돌리지 않는다는 전제로 센다.
 */
public class QueryCounter {

    private final Statistics statistics;

    public QueryCounter(EntityManagerFactory entityManagerFactory) {
        this.statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        // 통계가 꺼져 있으면 항상 0 을 세어 쿼리 수 테스트가 아무것도 검증하지 않고 통과한다
        if (!statistics.isStatisticsEnabled()) {
            throw new IllegalStateException("hibernate.generate_statistics 를 켜야 쿼리 수를 셀 수 있다");
        }
    }

    /**
     * 동작을 실행하는 동안 준비한 SQL 문 수를 센다. 동작 전에 쌓인 쓰기를 함께 세지 않도록 호출하는 쪽이 먼저 flush 한다.
     *
     * @param action 셀 동작
     * @return 실행한 SQL 문 수
     */
    public long count(Runnable action) {
        statistics.clear();
        action.run();
        return statistics.getPrepareStatementCount();
    }
}
