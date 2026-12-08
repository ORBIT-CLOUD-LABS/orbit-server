package com.orbit.server.global.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.LoggerFactory;
import org.slf4j.event.KeyValuePair;

/**
 * 한 클래스의 로그 이벤트를 모아 key-value 를 꺼내 보는 테스트 도구.
 *
 * <p>테스트는 텍스트 로그로 출력해 key-value 가 출력에 보이지 않으므로, JSON 필드로 나갈 값을 출력이 아닌 이벤트에서 확인한다.
 * try-with-resources 로 써서 테스트가 끝나면 떼어 낸다.
 */
public final class LogKeyValueCaptor implements AutoCloseable {

    private final Logger logger;
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    private LogKeyValueCaptor(Logger logger) {
        this.logger = logger;
        appender.start();
        logger.addAppender(appender);
    }

    public static LogKeyValueCaptor of(Class<?> type) {
        return new LogKeyValueCaptor((Logger) LoggerFactory.getLogger(type));
    }

    /** 메시지 형식이 {@code messagePrefix} 로 시작하는 로그 하나의 key-value. 그런 로그가 하나가 아니면 실패한다. */
    public Map<String, Object> keyValuesOf(String messagePrefix) {
        List<ILoggingEvent> matched = appender.list.stream()
                .filter(event -> event.getMessage().startsWith(messagePrefix))
                .toList();
        if (matched.size() != 1) {
            throw new AssertionError("'" + messagePrefix + "' 로 시작하는 로그가 하나가 아닙니다: " + matched.size() + "개");
        }
        return toMap(matched.getFirst().getKeyValuePairs());
    }

    private static Map<String, Object> toMap(List<KeyValuePair> pairs) {
        Map<String, Object> keyValues = new LinkedHashMap<>();
        if (pairs != null) {
            pairs.forEach(pair -> keyValues.put(pair.key, pair.value));
        }
        return keyValues;
    }

    @Override
    public void close() {
        logger.detachAppender(appender);
        appender.stop();
    }
}
