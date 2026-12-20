package com.lostfound.util;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.SessionCookieConfig;
import jakarta.servlet.annotation.WebListener;

/**
 * Configures session cookie security programmatically (zero XML / no web.xml).
 *
 * <ul>
 *   <li>HttpOnly: true (blocks JavaScript access to JSESSIONID)</li>
 *   <li>SameSite: Lax (Jakarta Servlet 6.0 native attribute on Tomcat 10.1)</li>
 *   <li>Secure: enabled when environment variable COOKIE_SECURE=true
 *       (leave unset/false for local HTTP development on localhost)</li>
 *   <li>Idle timeout: 30 minutes</li>
 * </ul>
 */
@WebListener
public class SessionConfigListener implements ServletContextListener {

    private static final int SESSION_TIMEOUT_MINUTES = 30;

    @Override
    public void contextInitialized(ServletContextEvent sce) {
        ServletContext context = sce.getServletContext();
        SessionCookieConfig cookieConfig = context.getSessionCookieConfig();

        cookieConfig.setHttpOnly(true);
        cookieConfig.setAttribute("SameSite", "Lax");

        String contextPath = context.getContextPath();
        cookieConfig.setPath((contextPath == null || contextPath.isEmpty()) ? "/" : contextPath);

        boolean secure = Boolean.parseBoolean(System.getenv("COOKIE_SECURE"));
        cookieConfig.setSecure(secure);

        context.setSessionTimeout(SESSION_TIMEOUT_MINUTES);
    }
}
