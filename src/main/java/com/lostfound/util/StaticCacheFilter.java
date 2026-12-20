package com.lostfound.util;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * Ensures browsers revalidate core static frontend assets after redeploys,
 * preventing stale cached JavaScript from calling obsolete endpoints.
 */
@WebFilter(urlPatterns = { "/", "/index.html", "/app.js", "/style.css" })
public class StaticCacheFilter implements Filter {

    @Override
    public void doFilter(ServletRequest req, ServletResponse resp, FilterChain chain)
            throws IOException, ServletException {
        if (resp instanceof HttpServletResponse httpResp) {
            httpResp.setHeader("Cache-Control", "no-cache, must-revalidate");
        }
        chain.doFilter(req, resp);
    }
}
