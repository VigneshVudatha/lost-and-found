package com.lostfound.servlet;

import com.lostfound.util.UploadUtil;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Safely serves validated uploaded item images stored outside the WAR.
 * Endpoint: GET /api/images/{uuid}.{ext}
 */
@WebServlet("/api/images/*")
public class ImageServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String pathInfo = req.getPathInfo();
        if (pathInfo == null || pathInfo.length() < 2) {
            resp.sendError(HttpServletResponse.SC_BAD_REQUEST, "Image filename is required.");
            return;
        }

        String filename = pathInfo.substring(1); // strip leading '/'
        if (!UploadUtil.isSafeFilename(filename)) {
            resp.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid image filename.");
            return;
        }

        Path uploadDir = UploadUtil.getUploadDir();
        Path file = uploadDir.resolve(filename).normalize();
        if (!file.startsWith(uploadDir) || !Files.isRegularFile(file)) {
            resp.sendError(HttpServletResponse.SC_NOT_FOUND, "Image not found.");
            return;
        }

        resp.setContentType(UploadUtil.contentTypeFor(filename));
        resp.setHeader("X-Content-Type-Options", "nosniff");
        resp.setHeader("Cache-Control", "public, max-age=86400");
        resp.setContentLengthLong(Files.size(file));
        Files.copy(file, resp.getOutputStream());
    }
}
