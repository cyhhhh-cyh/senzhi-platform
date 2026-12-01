package cn.senzhi;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.bind.annotation.*;

@RestController
public class LocalControl {
  private final ConfigurableApplicationContext context;

  public LocalControl(ConfigurableApplicationContext context) {
    this.context = context;
  }

  @PostMapping("/api/local/stop")
  public Map<String, Boolean> stop(
      HttpServletRequest r,
      @RequestHeader(value = "X-Senzhi-Stop", defaultValue = "") String supplied)
      throws Exception {
    String token = System.getenv("SENZHI_STOP_TOKEN");
    if (token == null
        || token.isEmpty()
        || !InetAddress.getByName(r.getRemoteAddr()).isLoopbackAddress()
        || !MessageDigest.isEqual(
            token.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8)))
      throw Accounts.missing();
    new Thread(
            () -> {
              try {
                Thread.sleep(350);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              context.close();
            },
            "local-shutdown")
        .start();
    return Map.of("ok", true);
  }
}
