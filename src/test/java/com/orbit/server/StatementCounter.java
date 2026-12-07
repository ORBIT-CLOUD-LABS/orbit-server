package com.orbit.server;

import com.mysql.cj.MysqlConnection;
import com.mysql.cj.Query;
import com.mysql.cj.interceptors.QueryInterceptor;
import com.mysql.cj.log.Log;
import com.mysql.cj.protocol.Resultset;
import com.mysql.cj.protocol.ServerSession;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 동작 하나가 DB 서버로 보낸 문장 수를 첫 키워드(SELECT, UPDATE, COMMIT, SET 등)별로 센다. 왕복 횟수가 늘지 않는지 테스트에서 확인할 때 쓴다.
 *
 * <p>{@link QueryCounter} 는 Hibernate 가 준비한 SQL 만 세므로, 드라이버가 트랜잭션 제어로 직접 보내는 {@code SET autocommit},
 * {@code SET SESSION TRANSACTION READ ONLY}, {@code COMMIT} 은 세지 못한다. 그래서 드라이버가 서버로 보내는 문장을 모두 거치는
 * Connector/J 의 {@link QueryInterceptor} 로 센다. 테스트 프로필의 {@code queryInterceptors} 드라이버 속성으로 등록한다.
 *
 * <p>인터셉터는 드라이버가 연결마다 만들어 Spring 이 주입할 수 없으므로 기록을 정적 필드에 둔다. 스케줄러 같은 백그라운드 작업의 문장이 섞이지 않도록
 * {@link #count} 를 부른 스레드가 보낸 문장만 센다.
 */
public class StatementCounter implements QueryInterceptor {

    private static final ThreadLocal<List<String>> RECORDING = new ThreadLocal<>();

    /**
     * 동작을 실행하는 동안 이 스레드가 서버로 보낸 문장 수를 센다.
     *
     * @param action 셀 동작
     * @return 첫 키워드(대문자)별 문장 수
     */
    public static Map<String, Long> count(Action action) throws Exception {
        List<String> statements = new ArrayList<>();
        RECORDING.set(statements);
        try {
            action.run();
        } finally {
            RECORDING.remove();
        }
        return statements.stream().collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    }

    @Override
    public <T extends Resultset> T preProcess(Supplier<String> sql, Query interceptedQuery) {
        List<String> statements = RECORDING.get();
        if (statements != null) {
            statements.add(firstKeyword(sql.get()));
        }
        return null;
    }

    private static String firstKeyword(String sql) {
        return sql.strip().split("\\s+", 2)[0].toUpperCase(Locale.ROOT);
    }

    @Override
    public QueryInterceptor init(MysqlConnection conn, Properties props, Log log) {
        return this;
    }

    @Override
    public boolean executeTopLevelOnly() {
        return true;
    }

    @Override
    public void destroy() {
        // 정리할 자원이 없다
    }

    @Override
    public <T extends Resultset> T postProcess(
            Supplier<String> sql, Query interceptedQuery, T originalResultSet, ServerSession serverSession) {
        return null;
    }

    /** MockMvc 요청처럼 검사 예외를 던지는 동작. */
    @FunctionalInterface
    public interface Action {
        void run() throws Exception;
    }
}
