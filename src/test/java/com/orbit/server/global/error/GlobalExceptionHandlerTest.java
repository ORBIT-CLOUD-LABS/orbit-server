package com.orbit.server.global.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.EOFException;
import java.io.IOException;
import java.sql.SQLException;
import org.hibernate.TransactionException;
import org.hibernate.exception.JDBCConnectionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("도메인 값 검증 실패는 400 INVALID_INPUT 으로 응답한다")
    void respondsBadRequestForInvalidValue() throws Exception {
        mockMvc.perform(get("/invalid-value"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));
    }

    @Test
    @DisplayName("오류는 공통 응답 형식으로 응답한다: isSuccess 는 false, data·error 는 null")
    void respondsInCommonFormat() throws Exception {
        mockMvc.perform(get("/invalid-value"))
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()))
                .andExpect(jsonPath("$.message").value(CommonErrorCode.INVALID_INPUT.getMessage()))
                .andExpect(jsonPath("$.data").isEmpty())
                .andExpect(jsonPath("$.error").isEmpty());
    }

    @Test
    @DisplayName("IllegalArgumentException 은 서버 오류가 가려지지 않도록 500 으로 응답한다")
    void respondsInternalServerErrorForIllegalArgument() throws Exception {
        mockMvc.perform(get("/illegal-argument"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INTERNAL_SERVER_ERROR.getCode()));
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: 업로드 크기 제한을 넘으면 413 CONTENT_TOO_LARGE 로 응답한다")
    void respondsContentTooLargeForMaxUploadSizeExceeded() throws Exception {
        mockMvc.perform(get("/max-upload-size-exceeded"))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.CONTENT_TOO_LARGE.getCode()));
    }

    @Test
    @DisplayName("#227: 클라이언트가 끊은 비동기 요청은 응답을 쓰지 않고 서버 오류 로그를 남기지 않는다")
    void ignoresDisconnectedClient(CapturedOutput output) throws Exception {
        mockMvc.perform(get("/disconnected-client")).andExpect(content().string(""));

        assertThat(output.getOut()).doesNotContain("예상하지 못한 서버 오류");
    }

    @Test
    @DisplayName("#253: 응답을 쓰는 중 클라이언트가 끊은 동기 요청은 응답을 쓰지 않고 서버 오류 로그를 남기지 않는다")
    void ignoresClientDisconnectedWhileWriting(CapturedOutput output) throws Exception {
        mockMvc.perform(get("/broken-pipe")).andExpect(content().string(""));

        assertThat(output.getOut()).doesNotContain("예상하지 못한 서버 오류");
    }

    @Test
    @DisplayName("#253: 클라이언트 끊김이 아닌 응답 쓰기 실패는 500 으로 응답하고 서버 오류 로그를 남긴다")
    void respondsInternalServerErrorForOtherWriteFailure(CapturedOutput output) throws Exception {
        mockMvc.perform(get("/serialization-failed"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INTERNAL_SERVER_ERROR.getCode()));

        assertThat(output.getOut()).contains("예상하지 못한 서버 오류");
    }

    @Test
    @DisplayName("#253: 응답을 쓰다 난 예외가 아니면 원인이 끊김처럼 보여도(DB 연결 EOF) 500 으로 응답하고 서버 오류 로그를 남긴다")
    void respondsInternalServerErrorForDbConnectionLostOutsideResponseWriting(CapturedOutput output) throws Exception {
        mockMvc.perform(get("/db-connection-lost"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INTERNAL_SERVER_ERROR.getCode()));

        assertThat(output.getOut()).contains("예상하지 못한 서버 오류");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/connection-unavailable",
                "/transaction-not-created",
                "/transaction-timed-out",
                "/query-timed-out",
                "/hibernate-transaction-timed-out",
                "/wrapped-hibernate-transaction-timed-out"
            })
    @DisplayName("#234·#246: DB 커넥션을 받지 못했거나 트랜잭션 시간이 초과되면 503 으로 응답하고 서버 오류 로그를 남기지 않는다")
    void respondsServiceUnavailableForOverload(String path, CapturedOutput output) throws Exception {
        mockMvc.perform(get(path))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.SERVICE_UNAVAILABLE.getCode()));

        assertThat(output.getOut()).doesNotContain("예상하지 못한 서버 오류");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/connection-unavailable", "/transaction-not-created", "/hibernate-transaction-timed-out"})
    @DisplayName("#273: 과부하로 503 을 응답할 때는 다시 보낼 때까지 기다릴 시간(초)을 Retry-After 로 알려 준다")
    void tellsRetryAfterForOverload(String path) throws Exception {
        mockMvc.perform(get(path))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "5"));
    }

    @Test
    @DisplayName("#273: 과부하가 아닌 서버 오류에는 Retry-After 를 붙이지 않는다")
    void doesNotTellRetryAfterForUnexpectedError() throws Exception {
        mockMvc.perform(get("/db-connection-lost"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().doesNotExist(HttpHeaders.RETRY_AFTER));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/hibernate-transaction-failed", "/wrapped-hibernate-transaction-failed"})
    @DisplayName("#246: 트랜잭션 시간 초과가 아닌 Hibernate 트랜잭션 오류는 500 으로 응답하고 서버 오류 로그를 남긴다")
    void respondsInternalServerErrorForOtherHibernateTransactionFailure(String path, CapturedOutput output)
            throws Exception {
        mockMvc.perform(get(path))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INTERNAL_SERVER_ERROR.getCode()));

        assertThat(output.getOut()).contains("예상하지 못한 서버 오류");
    }

    @Test
    @DisplayName("#261: 다시 시도해도 데드락으로 롤백되면 409 CONFLICT 로 응답하고 서버 오류 로그를 남기지 않는다")
    void respondsConflictForDeadlock(CapturedOutput output) throws Exception {
        mockMvc.perform(get("/deadlock"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.CONFLICT.getCode()));

        assertThat(output.getOut()).doesNotContain("예상하지 못한 서버 오류");
    }

    @RestController
    static class ThrowingController {

        @GetMapping("/deadlock")
        void throwDeadlock() {
            throw new CannotAcquireLockException("Deadlock found when trying to get lock; try restarting transaction");
        }

        @GetMapping("/connection-unavailable")
        void throwDataAccessResourceFailure() {
            throw new DataAccessResourceFailureException("Unable to acquire JDBC Connection");
        }

        @GetMapping("/transaction-not-created")
        void throwCannotCreateTransaction() {
            throw new CannotCreateTransactionException("Could not open JPA EntityManager for transaction");
        }

        @GetMapping("/transaction-timed-out")
        void throwTransactionTimedOut() {
            throw new TransactionTimedOutException("Transaction timed out");
        }

        @GetMapping("/query-timed-out")
        void throwQueryTimeout() {
            throw new QueryTimeoutException("Statement cancelled due to timeout");
        }

        private static final String TRANSACTION_TIMEOUT = "Transaction timeout expired";
        private static final String OTHER_TRANSACTION_FAILURE = "Unable to rollback against JDBC Connection";

        @GetMapping("/hibernate-transaction-timed-out")
        void throwHibernateTransactionTimeout() {
            throw new TransactionException(TRANSACTION_TIMEOUT);
        }

        @GetMapping("/wrapped-hibernate-transaction-timed-out")
        void throwWrappedHibernateTransactionTimeout() {
            throw new JpaSystemException(new TransactionException(TRANSACTION_TIMEOUT));
        }

        @GetMapping("/hibernate-transaction-failed")
        void throwHibernateTransactionFailure() {
            throw new TransactionException(OTHER_TRANSACTION_FAILURE);
        }

        @GetMapping("/wrapped-hibernate-transaction-failed")
        void throwWrappedHibernateTransactionFailure() {
            throw new JpaSystemException(new TransactionException(OTHER_TRANSACTION_FAILURE));
        }

        @GetMapping("/disconnected-client")
        void throwAsyncRequestNotUsable() throws AsyncRequestNotUsableException {
            throw new AsyncRequestNotUsableException("Servlet container error notification for disconnected client");
        }

        @GetMapping("/broken-pipe")
        void throwBrokenPipe() {
            throw new HttpMessageNotWritableException(
                    "Could not write JSON: ServletOutputStream failed to write", new IOException("Broken pipe"));
        }

        @GetMapping("/serialization-failed")
        void throwSerializationFailure() {
            throw new HttpMessageNotWritableException(
                    "Could not write JSON", new IllegalStateException("No serializer found"));
        }

        // Repository 프록시를 거치지 않은 지연 로딩 중 MySQL 연결이 끊기면 Spring 이 변환하지 않은 Hibernate 예외로 온다
        @GetMapping("/db-connection-lost")
        void throwDbConnectionLost() {
            throw new JDBCConnectionException(
                    "Unable to acquire JDBC Connection",
                    new SQLException(
                            "Communications link failure", new EOFException("Can not read response from server")));
        }

        @GetMapping("/max-upload-size-exceeded")
        void throwMaxUploadSizeExceeded() {
            throw new MaxUploadSizeExceededException(1024);
        }

        @GetMapping("/invalid-value")
        void throwInvalidValue() {
            throw new InvalidValueException("값이 올바르지 않습니다.");
        }

        @GetMapping("/illegal-argument")
        void throwIllegalArgument() {
            throw new IllegalArgumentException("서버 내부 오류");
        }
    }
}
