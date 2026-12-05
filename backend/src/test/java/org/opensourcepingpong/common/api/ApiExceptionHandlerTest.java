package org.opensourcepingpong.common.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;
import org.opensourcepingpong.community.ForumController.ReportStatus;
import org.springframework.http.HttpStatus;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

class ApiExceptionHandlerTest {
  private final ApiExceptionHandler handler = new ApiExceptionHandler();

  @Test
  void typeMismatchIsReportedAsBadRequest() {
    var exception = new MethodArgumentTypeMismatchException(
        "INVALID", ReportStatus.class, "status", null, new IllegalArgumentException("No enum constant"));

    var response = handler.typeMismatch(exception);

    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    ApiResponse<Void> body = response.getBody();
    assertNotNull(body);
    assertEquals(false, body.success());
    assertEquals("INVALID_PARAMETER", body.code());
    assertEquals("参数 status 取值无效", body.message());
  }

  @Test
  void unsupportedMethodIsReportedAsMethodNotAllowed() {
    var response = handler.methodNotSupported(new HttpRequestMethodNotSupportedException("GET"));

    assertEquals(HttpStatus.METHOD_NOT_ALLOWED, response.getStatusCode());
    ApiResponse<Void> body = response.getBody();
    assertNotNull(body);
    assertEquals(false, body.success());
    assertEquals("METHOD_NOT_ALLOWED", body.code());
  }
}
