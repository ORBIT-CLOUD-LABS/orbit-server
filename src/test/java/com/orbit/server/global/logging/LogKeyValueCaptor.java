package com.orbit.server.global.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.LoggerFactory;
import org.slf4j.event.KeyValuePair;

/**
 * 한 클래스의 로그 이벤트를 모아 key-value·레벨·메시지를 꺼내 보는 테스트 도구.
 *
 * <p>테스트는 텍스트 로그로 출력해 key-value 가 출력에 보이지 않으므로, JSON 필드로 나갈 값을 출력이 아닌 이벤트에서 확인한다.
 * try-with-resources 로 써서 테스트가 끝나면 떼어 낸다.
 */
public final class LogKeyValueCaptor implements AutoCloseable {

    private final Logger logger;
    private final Level originalLevel;
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    // 같은 JVM 에서 Spring 컨텍스트 테스트가 먼저 돌면 루트 레벨이 INFO 로 잡혀 DEBUG 로그가 appender 에 오지 않으므로,
    // 잡는 동안만 이 로거를 DEBUG 로 내린다
    private LogKeyValueCaptor(Logger logger) {
        this.logger = logger;
        this.originalLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        appender.start();
        logger.addAppender(appender);
    }

    public static LogKeyValueCaptor of(Class<?> type) {
        return new LogKeyValueCaptor((Logger) LoggerFactory.getLogger(type));
    }

    /** 메시지 형식이 {@code messagePrefix} 로 시작하는 로그 하나의 key-value. 그런 로그가 하나가 아니면 실패한다. */
    public Map<String, Object> keyValuesOf(String messagePrefix) {
        return toMap(single(messagePrefix).getKeyValuePairs());
    }

    /** 메시지 형식이 {@code messagePrefix} 로 시작하는 로그 하나의 레벨. 그런 로그가 하나가 아니면 실패한다. */
    public Level levelOf(String messagePrefix) {
        return single(messagePrefix).getLevel();
    }

    /** 메시지 형식이 {@code messagePrefix} 로 시작하는 로그 하나의 인자를 채운 메시지. 그런 로그가 하나가 아니면 실패한다. */
    public String formattedMessageOf(String messagePrefix) {
        return single(messagePrefix).getFormattedMessage();
    }

    /** @return 메시지 형식이 {@code messagePrefix} 로 시작하는 로그 수 */
    public long countOf(String messagePrefix) {
        return matching(messagePrefix).size();
    }

    private ILoggingEvent single(String messagePrefix) {
        List<ILoggingEvent> matched = matching(messagePrefix);
        if (matched.size() != 1) {
            throw new AssertionError("'" + messagePrefix + "' 로 시작하는 로그가 하나가 아닙니다: " + matched.size() + "개");
        }
        return matched.getFirst();
    }

    private List<ILoggingEvent> matching(String messagePrefix) {
        return appender.list.stream()
                .filter(event -> event.getMessage().startsWith(messagePrefix))
                .toList();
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
        logger.setLevel(originalLevel);
    }
}
