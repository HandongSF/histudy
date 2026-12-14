package edu.handong.csee.histudy.controller;

import edu.handong.csee.histudy.dto.ExceptionResponse;
import edu.handong.csee.histudy.dto.UserDto;
import edu.handong.csee.histudy.exception.AcademicTermNotFoundException;
import edu.handong.csee.histudy.exception.BannerNotFoundException;
import edu.handong.csee.histudy.exception.CourseInUseException;
import edu.handong.csee.histudy.exception.CourseNotFoundException;
import edu.handong.csee.histudy.exception.DuplicateAcademicTermException;
import edu.handong.csee.histudy.exception.ForbiddenException;
import edu.handong.csee.histudy.exception.InvalidCredentialException;
import edu.handong.csee.histudy.exception.MissingEmailException;
import edu.handong.csee.histudy.exception.MissingParameterException;
import edu.handong.csee.histudy.exception.MissingSubException;
import edu.handong.csee.histudy.exception.MissingTokenException;
import edu.handong.csee.histudy.exception.NoCurrentTermFoundException;
import edu.handong.csee.histudy.exception.NoStudyApplicationFound;
import edu.handong.csee.histudy.exception.ReportNotFoundException;
import edu.handong.csee.histudy.exception.StudyGroupNotFoundException;
import edu.handong.csee.histudy.exception.UserAlreadyExistsException;
import edu.handong.csee.histudy.exception.UserNotFoundException;
import edu.handong.csee.histudy.service.DiscordService;
import io.jsonwebtoken.JwtException;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class ExceptionController {

  private static final String REQUEST_ID_HEADER = "X-Request-ID";
  private static final String REQUEST_ID_MDC_KEY = "request_id";
  private static final Pattern REQUEST_ID_PATTERN =
      Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

  private final DiscordService discordService;

  private ResponseEntity<ExceptionResponse> createErrorResponse(
      HttpStatus status, String message, WebRequest request) {
    return createErrorResponse(status, message, resolveRequestId(request));
  }

  private ResponseEntity<ExceptionResponse> createErrorResponse(
      HttpStatus status, String message, String requestId) {
    return createErrorResponse(status, message, requestId, null);
  }

  private ResponseEntity<ExceptionResponse> createErrorResponse(
      HttpStatus status, String message, String requestId, String errorId) {
    return ResponseEntity.status(status)
        .body(
            ExceptionResponse.builder()
                .status(status)
                .message(message)
                .requestId(requestId)
                .errorId(errorId)
                .build());
  }

  @ExceptionHandler({
    MissingParameterException.class,
    MissingEmailException.class,
    MissingSubException.class
  })
  public ResponseEntity<ExceptionResponse> handleBadRequest(Exception e, WebRequest request) {
    return createErrorResponse(HttpStatus.BAD_REQUEST, e.getMessage(), request);
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<ExceptionResponse> handleHttpMessageNotReadable(
      HttpMessageNotReadableException e, WebRequest request) {
    return createErrorResponse(HttpStatus.BAD_REQUEST, "Invalid request format", request);
  }

  // CONTENT_TOO_LARGE would change the "error" reason phrase clients receive.
  @SuppressWarnings("deprecation")
  @ExceptionHandler(MaxUploadSizeExceededException.class)
  public ResponseEntity<ExceptionResponse> handleMaxUploadSizeExceeded(
      MaxUploadSizeExceededException e, WebRequest request) {
    return createErrorResponse(HttpStatus.PAYLOAD_TOO_LARGE, "업로드 가능한 파일 용량을 초과했습니다.", request);
  }

  @ExceptionHandler({
    JwtException.class,
    MissingTokenException.class,
    InvalidCredentialException.class
  })
  public ResponseEntity<ExceptionResponse> handleUnauthorized(Exception e, WebRequest request) {
    String requestId = resolveRequestId(request);
    log.warn(
        "authentication_failed request_id={} exception_type={}",
        requestId,
        e.getClass().getSimpleName());
    String message = e instanceof MissingTokenException ? "토큰이 존재하지 않습니다." : "인증 정보가 유효하지 않습니다.";
    return createErrorResponse(HttpStatus.UNAUTHORIZED, message, requestId);
  }

  @ExceptionHandler(ForbiddenException.class)
  public ResponseEntity<ExceptionResponse> handleForbidden(
      ForbiddenException e, WebRequest request) {
    String requestId = resolveRequestId(request);
    log.warn(
        "authorization_denied request_id={} exception_type={}",
        requestId,
        e.getClass().getSimpleName());
    return createErrorResponse(HttpStatus.FORBIDDEN, "권한이 없습니다.", requestId);
  }

  @ExceptionHandler({
    AcademicTermNotFoundException.class,
    BannerNotFoundException.class,
    CourseNotFoundException.class,
    StudyGroupNotFoundException.class,
    ReportNotFoundException.class,
    NoCurrentTermFoundException.class,
    NoStudyApplicationFound.class
  })
  public ResponseEntity<ExceptionResponse> handleNotFound(Exception e, WebRequest request) {
    return createErrorResponse(HttpStatus.NOT_FOUND, e.getMessage(), request);
  }

  @ExceptionHandler(UserNotFoundException.class)
  public ResponseEntity<UserDto.UserLogin> handleUserNotFound() {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(UserDto.UserLogin.builder().isRegistered(false).build());
  }

  @ExceptionHandler({
    CourseInUseException.class,
    DuplicateAcademicTermException.class,
    UserAlreadyExistsException.class
  })
  public ResponseEntity<ExceptionResponse> handleConflict(Exception e, WebRequest request) {
    return createErrorResponse(HttpStatus.CONFLICT, e.getMessage(), request);
  }

  @ExceptionHandler(RuntimeException.class)
  public ResponseEntity<ExceptionResponse> runtimeException(Exception e, WebRequest request) {
    String requestId = resolveRequestId(request);
    String errorId = UUID.randomUUID().toString();
    log.error(
        "unhandled_exception request_id={} error_id={} exception_type={}",
        requestId,
        errorId,
        e.getClass().getSimpleName(),
        e);
    discordService.notifyException(e, request, requestId, errorId);
    return createErrorResponse(
        HttpStatus.INTERNAL_SERVER_ERROR, "서버 내부 오류가 발생했습니다.", requestId, errorId);
  }

  private String resolveRequestId(WebRequest request) {
    String requestId = MDC.get(REQUEST_ID_MDC_KEY);
    if (isValidRequestId(requestId)) {
      return requestId;
    }

    if (request == null) {
      return UUID.randomUUID().toString();
    }

    String requestHeaderId = request.getHeader(REQUEST_ID_HEADER);
    if (isValidRequestId(requestHeaderId)) {
      return requestHeaderId;
    }

    return UUID.randomUUID().toString();
  }

  private boolean isValidRequestId(String requestId) {
    return requestId != null && REQUEST_ID_PATTERN.matcher(requestId).matches();
  }
}
