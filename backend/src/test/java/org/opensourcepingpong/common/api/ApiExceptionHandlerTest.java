package org.opensourcepingpong.common.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;
import org.opensourcepingpong.community.ForumController.ReportStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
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

  @Test
  void missingParameterIsReportedAsBadRequest() {
    var response = handler.missingParameter(new MissingServletRequestParameterException("seed", "long"));

    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    ApiResponse<Void> body = response.getBody();
    assertNotNull(body);
    assertEquals(false, body.success());
    assertEquals("INVALID_PARAMETER", body.code());
    assertEquals("缺少必填参数 seed", body.message());
  }

  @Test
  void unreadableBodyIsReportedAsBadRequest() {
    var response = handler.unreadableBody(new HttpMessageNotReadableException("bad json"));

    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    ApiResponse<Void> body = response.getBody();
    assertNotNull(body);
    assertEquals(false, body.success());
    assertEquals("INVALID_REQUEST_BODY", body.code());
  }

  @Test
  void noResourceIsReportedAsNotFound() {
    var response = handler.noResource(new org.springframework.web.servlet.resource.NoResourceFoundException(
        org.springframework.http.HttpMethod.GET, "/missing"));

    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    ApiResponse<Void> body = response.getBody();
    assertNotNull(body);
    assertEquals("ROUTE_NOT_FOUND", body.code());
  }

  @Test
  void oversizedUploadIsReportedAsPayloadTooLarge() {
    var response = handler.oversizedUpload(new org.springframework.web.multipart.MaxUploadSizeExceededException(4194304));

    assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, response.getStatusCode());
    ApiResponse<Void> body = response.getBody();
    assertNotNull(body);
    assertEquals("FILE_TOO_LARGE", body.code());
  }

  @Test
  void duplicateKeyIsReportedAsConflict() {
    var response = handler.duplicateKey(new DuplicateKeyException("duplicate key"));

    assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
    ApiResponse<Void> body = response.getBody();
    assertNotNull(body);
    assertEquals(false, body.success());
    assertEquals("CONFLICT", body.code());
  }
}
