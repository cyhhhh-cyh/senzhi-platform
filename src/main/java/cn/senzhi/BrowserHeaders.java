package cn.senzhi;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.net.URI;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class BrowserHeaders extends OncePerRequestFilter {
  @Override
  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    res.setHeader("X-Content-Type-Options", "nosniff");
    res.setHeader("Referrer-Policy", "same-origin");
    res.setHeader(
        "Content-Security-Policy",
        "default-src 'self'; img-src 'self' blob: data:; style-src 'self' 'unsafe-inline';"
            + " script-src 'self'; connect-src 'self'; frame-ancestors 'none'; frame-src 'none';"
            + " base-uri 'self'; form-action 'self'");
    String origin = req.getHeader("Origin");
    if ("POST".equals(req.getMethod()) && origin != null) {
      boolean match = false;
      try {
        URI uri = URI.create(origin);
        match =
            req.getScheme().equalsIgnoreCase(uri.getScheme())
                && req.getHeader("Host").equalsIgnoreCase(uri.getRawAuthority());
      } catch (IllegalArgumentException ignored) {
      }
      if (!match) {
        res.sendError(403);
        return;
      }
    }
    chain.doFilter(req, res);
  }
}
