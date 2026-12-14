package cn.senzhi;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 浏览器安全响应头过滤器。
 * 蔡元涵负责（系统架构与平台基座 / 交互与安全要求）。
 *
 * 1. 给每个响应加安全头：禁止猜 MIME 类型、限制资源来源（CSP）、禁止被别的网站嵌进 iframe。
 * 2. 防 CSRF：POST 请求如果带了 Origin 头，必须和本站的协议+域名一致，否则拒绝。
 */
@Component
public class BrowserHeaders extends OncePerRequestFilter {

  @Override
  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {

    res.setHeader("X-Content-Type-Options", "nosniff");
    res.setHeader("Referrer-Policy", "same-origin");
    String contentPolicy =
        "default-src 'self'; img-src 'self' blob: data:; style-src 'self' 'unsafe-inline';"
            + " script-src 'self'; connect-src 'self'; frame-ancestors 'none'; frame-src 'none';"
            + " base-uri 'self'; form-action 'self'";
    String path = req.getServletPath();
    if ("/identify".equals(path) || "/identify/upload".equals(path) || "/identify/try".equals(path)) {
      // 上传页的录音预览使用浏览器为本地文件创建的 blob 地址。
      contentPolicy += "; media-src 'self' blob:";
    }
    res.setHeader("Content-Security-Policy", contentPolicy);

    // 防 CSRF：跨站提交的请求浏览器会自动带上 Origin 头，这里校验它与本站一致
    String origin = req.getHeader("Origin");
    if ("POST".equals(req.getMethod()) && origin != null) {
      boolean match = false;
      try {
        URI uri = URI.create(origin);
        String host = req.getHeader("Host");
        match =
            req.getScheme().equalsIgnoreCase(uri.getScheme())
                && host != null
                && host.equalsIgnoreCase(uri.getRawAuthority());
      } catch (IllegalArgumentException ignored) {
        // Origin 不是合法 URL 时按不匹配处理
      }
      if (!match) {
        res.sendError(403);
        return;
      }
    }
    chain.doFilter(req, res);
  }
}
