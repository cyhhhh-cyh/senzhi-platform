package cn.senzhi;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * 本地停止服务接口。
 * 蔡元涵负责（系统架构与平台基座 / 部署脚本）。
 *
 * “停止森知.cmd”脚本调用这个接口来关停服务。
 * 安全限制：必须来自本机、必须带对脚本生成的随机令牌，防止远程被人关闭。
 */
@RestController
public class LocalControl {

  private final ConfigurableApplicationContext context; // 用来关闭 Spring 容器

  public LocalControl(ConfigurableApplicationContext context) {
    this.context = context;
  }

  @PostMapping("/api/local/stop")
  public Map<String, Boolean> stop(
      HttpServletRequest req,
      @RequestHeader(value = "X-Senzhi-Stop", defaultValue = "") String supplied)
      throws Exception {

    String token = System.getenv("SENZHI_STOP_TOKEN"); // 启动脚本设置的随机令牌
    boolean loopback = InetAddress.getByName(req.getRemoteAddr()).isLoopbackAddress();
    if (token == null
        || token.isEmpty()
        || !loopback
        || !MessageDigest.isEqual(
            token.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8))) {
      throw Accounts.missing(); // 校验不通过，伪装成 404
    }

    // 延迟一小会儿再关闭，保证当前响应先发回给脚本
    new Thread(
            new Runnable() {
              @Override
              public void run() {
                try {
                  Thread.sleep(350);
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
                context.close();
              }
            },
            "local-shutdown")
        .start();
    return Map.of("ok", true);
  }
}
