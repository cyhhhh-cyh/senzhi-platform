package cn.senzhi;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.*;
import java.io.IOException;

@WebServlet("/preferences/display")
public class PreferenceServlet extends HttpServlet {
  @Override
  protected void doPost(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    String density = "compact".equals(request.getParameter("density")) ? "compact" : "normal";
    var cookie = new Cookie("notebookDensity", density);
    cookie.setPath("/");
    cookie.setMaxAge(30 * 86400);
    cookie.setHttpOnly(true);
    response.addCookie(cookie);
    response.sendRedirect("/notebook");
  }
}
