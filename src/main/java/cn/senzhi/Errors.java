package cn.senzhi;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

/**
 * 全局异常处理。
 * 蔡元涵负责（系统架构与平台基座）。
 *
 * 业务代码里抛出 ResponseStatusException 时，统一在这里
 * 转成 {"message": "中文提示"} 的 JSON 返回给前端，
 * 前端 app.js 的 api() 函数再把它显示给用户。
 */
@RestControllerAdvice
public class Errors {

  /** 业务异常：返回对应的状态码 + 中文提示。 */
  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<?> known(ResponseStatusException e) {
    String message = e.getReason() == null ? "请求失败" : e.getReason();
    return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", message));
  }

  /** 上传文件超过 10MB 限制。 */
  @ExceptionHandler(MaxUploadSizeExceededException.class)
  ResponseEntity<?> large() {
    return ResponseEntity.status(413).body(Map.of("message", "请上传 10 MB 以内的图片"));
  }
}
