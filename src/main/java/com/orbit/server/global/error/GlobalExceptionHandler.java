package com.orbit.server.global.error;

import com.orbit.server.global.response.ApiResponse;
import jakarta.validation.ConstraintViolationException;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.TransactionException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.util.DisconnectedClientHelper;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    // 출처: Hibernate 7.4 JdbcCoordinatorImpl.determineRemainingTransactionTimeOutPeriod. 문장이 바뀌면
    // HibernateTransactionTimeoutTest 가 실패한다
    private static final String HIBERNATE_TRANSACTION_TIMEOUT = "Transaction timeout expired";

    // 과부하로 503 을 받은 클라이언트가 바로 다시 보내 대기열을 더 밀지 않도록 알려 주는 대기 시간(#273).
    // 커넥션 풀 고갈은 단계 시작 같은 순간적인 몰림이라 짧게 두되, 바로 재시도하지 않을 만큼은 띄운다
    private static final Duration OVERLOAD_RETRY_AFTER = Duration.ofSeconds(5);

    private static final DisconnectedClientHelper DISCONNECTED_CLIENT_HELPER =
            new DisconnectedClientHelper("com.orbit.server.global.error.DisconnectedClient");

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusinessException(BusinessException e) {
        ErrorCode errorCode = e.getErrorCode();
        log.info("비즈니스 예외 발생: code={}", errorCode.getCode());
        return respond(errorCode);
    }

    @ExceptionHandler({
        MethodArgumentNotValidException.class,
        HandlerMethodValidationException.class,
        MethodArgumentTypeMismatchException.class,
        HttpMessageNotReadableException.class,
        ServletRequestBindingException.class,
        BindException.class,
        ConstraintViolationException.class
    })
    public ResponseEntity<ApiResponse<Void>> handleInvalidInput(Exception e) {
        log.info("요청 값 검증 실패: exception={}", e.getClass().getSimpleName());
        return respond(CommonErrorCode.INVALID_INPUT);
    }

    // IllegalArgumentException 은 서버 버그·프레임워크 내부에서도 던져지므로 400 으로 매핑하지 않고 500 으로 둔다
    @ExceptionHandler(InvalidValueException.class)
    public ResponseEntity<ApiResponse<Void>> handleInvalidValue(InvalidValueException e) {
        log.info("도메인 값 검증 실패: {}", e.getMessage());
        return respond(CommonErrorCode.INVALID_INPUT);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return respond(CommonErrorCode.METHOD_NOT_ALLOWED);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        return respond(CommonErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        return respond(CommonErrorCode.NOT_ACCEPTABLE);
    }

    // 업로드 크기 제한(spring.servlet.multipart)을 넘은 요청은 서버 오류가 아니므로 500 으로 떨어지지 않게 막는다
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleMaxUploadSizeExceeded(MaxUploadSizeExceededException e) {
        log.info("업로드 크기 제한 초과: maxUploadSize={}", e.getMaxUploadSize());
        return respond(CommonErrorCode.CONTENT_TOO_LARGE);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResourceFound(NoResourceFoundException e) {
        return respond(CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleDataIntegrityViolation(DataIntegrityViolationException e) {
        log.warn("데이터 무결성 제약 위반으로 요청이 충돌했습니다: exception={}", e.getClass().getSimpleName());
        return respond(CommonErrorCode.CONFLICT);
    }

    // 데드락은 코드 결함이 아니라 동시 요청끼리의 충돌이라, 같은 요청을 다시 보내면 되는 409 로 구분한다.
    // 다시 시도하는 서비스(차량 등록)는 재시도 후에도 남은 데드락만 여기로 온다. 잠금 대기 시간 초과(PessimisticLockingFailureException)는
    // 다른 원인일 수 있어 지금처럼 500 으로 둔다 (#261)
    @ExceptionHandler(CannotAcquireLockException.class)
    public ResponseEntity<ApiResponse<Void>> handleDeadlock(CannotAcquireLockException e) {
        log.warn("동시 요청과 데드락이 나 요청을 처리하지 못했습니다: exception={}", e.getClass().getSimpleName());
        return respond(CommonErrorCode.CONFLICT);
    }

    // 커넥션 풀이 바닥나거나 트랜잭션 시간이 초과된 것은 코드 결함이 아니라 과부하라 503 으로 구분한다.
    // SQL 실행 중에 남은 트랜잭션 시간이 다 되면 드라이버의 문장 타임아웃으로 끊겨 TransactionTimedOutException 이 아닌 QueryTimeoutException 이 된다.
    // 과부하 동안 stack trace 가 로그를 덮지 않도록 예외와 근본 원인의 이름만 남긴다. 근본 원인으로 풀 고갈과 DB 장애·접속 설정 오류를 구분한다(#234)
    @ExceptionHandler({
        DataAccessResourceFailureException.class,
        CannotCreateTransactionException.class,
        TransactionTimedOutException.class,
        QueryTimeoutException.class
    })
    public ResponseEntity<ApiResponse<Void>> handleServiceUnavailable(Exception e) {
        log.warn(
                "DB 를 쓸 수 없어 요청을 처리하지 못했습니다: exception={}, cause={}",
                e.getClass().getSimpleName(),
                NestedExceptionUtils.getMostSpecificCause(e).getClass().getSimpleName());
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(OVERLOAD_RETRY_AFTER.toSeconds()));
        return respond(CommonErrorCode.SERVICE_UNAVAILABLE, headers);
    }

    // Hibernate 는 SQL 을 준비할 때 남은 트랜잭션 시간이 없으면 전용 하위 타입 없이 TransactionException 을 던져, 시간 초과는 문장으로만 구분된다.
    // 엔티티 지연 로딩처럼 Repository 프록시를 거치지 않으면 그대로, 거치면 JpaSystemException 에 감싸여 온다.
    // 시간 초과가 아닌 트랜잭션 오류는 코드·설정 결함일 수 있어 500 으로 둔다(#246)
    @ExceptionHandler({TransactionException.class, JpaSystemException.class})
    public ResponseEntity<ApiResponse<Void>> handleHibernateTransactionFailure(Exception e) {
        if (NestedExceptionUtils.getMostSpecificCause(e) instanceof TransactionException cause
                && HIBERNATE_TRANSACTION_TIMEOUT.equals(cause.getMessage())) {
            return handleServiceUnavailable(e);
        }
        return handleUnexpected(e);
    }

    // 응답을 쓰는 중 클라이언트가 연결을 끊은 것은 서버 오류가 아니다. 끊긴 연결에 본문을 쓰면 다시 실패하므로 응답을 쓰지 않고,
    // 에러 로그 집계에 잡히지 않도록 전용 로거에 DEBUG 로만 남긴다. 동기 요청은 Broken pipe 가 HttpMessageNotWritableException 에 감싸여 오고,
    // SSE 같은 비동기 요청은 AsyncRequestNotUsableException 으로 온다(#227·#253).
    // 판별 기준(원인 체인의 EOFException, "connection reset by peer" 등)은 DB 연결 장애에도 맞으므로 응답을 쓰다 난 예외에만 적용한다.
    // 모든 예외에 적용하면 Spring 이 변환하지 않은 Hibernate JDBCConnectionException 이 끊김으로 숨겨져 200 빈 응답이 나간다
    @ExceptionHandler({HttpMessageNotWritableException.class, AsyncRequestNotUsableException.class})
    public ResponseEntity<ApiResponse<Void>> handleResponseWriteFailure(Exception e) {
        if (DISCONNECTED_CLIENT_HELPER.checkAndLogClientDisconnectedException(e)) {
            return null;
        }
        return handleUnexpected(e);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception e) {
        log.error("예상하지 못한 서버 오류가 발생했습니다.", e);
        return respond(CommonErrorCode.INTERNAL_SERVER_ERROR);
    }

    // 요청이 text/event-stream 처럼 JSON 이 아닌 형식만 받는 API 여도 오류 본문을 비우지 않도록 형식을 정해 둔다.
    // 정하지 않으면 핸들러의 produces 로 협상해 JSON 을 쓸 수 없어 본문 없이 상태 코드만 나간다
    private ResponseEntity<ApiResponse<Void>> respond(ErrorCode errorCode) {
        return respond(errorCode, new HttpHeaders());
    }

    private ResponseEntity<ApiResponse<Void>> respond(ErrorCode errorCode, HttpHeaders headers) {
        return ResponseEntity.status(errorCode.getStatus())
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiResponse.failure(errorCode));
    }
}
