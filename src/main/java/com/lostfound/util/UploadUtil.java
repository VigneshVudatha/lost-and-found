package com.lostfound.util;

import jakarta.servlet.http.Part;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Validates and stores uploaded item images safely on disk outside the WAR.
 *
 * <ul>
 *   <li>Upload directory: env var {@code UPLOAD_DIR}, JVM property {@code -Dupload.dir},
 *       or default {@code <user.home>/lost-and-found-uploads}</li>
 *   <li>Allowed formats: JPEG, PNG, WebP, GIF (verified by MIME type AND magic bytes)</li>
 *   <li>Maximum file size: 5 MB</li>
 *   <li>Filenames are replaced with random UUIDs to prevent path traversal</li>
 * </ul>
 */
public final class UploadUtil {

    public static final long MAX_FILE_SIZE_BYTES = 5L * 1024 * 1024; // 5 MB

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp",
            "image/gif"
    );

    private static final Pattern SAFE_FILENAME =
            Pattern.compile("^[a-f0-9-]{36}\\.(jpg|png|webp|gif)$");

    private UploadUtil() {
        // Utility class: prevent instantiation
    }

    public static Path getUploadDir() throws IOException {
        String configured = System.getenv("UPLOAD_DIR");
        if (configured == null || configured.isBlank()) {
            configured = System.getProperty("upload.dir");
        }

        Path dir = (configured != null && !configured.isBlank())
                ? Path.of(configured.trim())
                : Path.of(System.getProperty("user.home"), "lost-and-found-uploads");

        Path normalized = dir.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            Files.createDirectories(normalized);
        }
        return normalized;
    }

    /**
     * Validates an uploaded image {@link Part} and saves it under a UUID filename.
     *
     * @return the safe generated filename (e.g. {@code 3f2504e0-...jpg}), or {@code null} if empty
     * @throws IllegalArgumentException if size or file type validation fails
     * @throws IOException              if writing to disk fails
     */
    public static String saveImage(Part part) throws IOException {
        if (part == null || part.getSize() == 0) {
            return null;
        }
        if (part.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new IllegalArgumentException("Image must be 5 MB or smaller.");
        }

        String contentType = part.getContentType();
        if (contentType == null || !ALLOWED_CONTENT_TYPES.contains(contentType.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Only JPEG, PNG, WebP, and GIF images are allowed.");
        }

        byte[] header = new byte[12];
        int headerRead;
        try (InputStream in = part.getInputStream()) {
            headerRead = in.readNBytes(header, 0, header.length);
        }

        String detectedExt = detectExtension(header, headerRead);
        if (detectedExt == null) {
            throw new IllegalArgumentException("Uploaded file is not a valid image.");
        }

        String filename = UUID.randomUUID().toString() + "." + detectedExt;
        Path dir = getUploadDir();
        Path target = dir.resolve(filename).normalize();
        if (!target.startsWith(dir)) {
            throw new IllegalArgumentException("Invalid upload path.");
        }

        try (InputStream in = part.getInputStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return filename;
    }

    public static void deleteQuietly(String filename) {
        if (!isSafeFilename(filename)) {
            return;
        }
        try {
            Path dir = getUploadDir();
            Path target = dir.resolve(filename).normalize();
            if (target.startsWith(dir)) {
                Files.deleteIfExists(target);
            }
        } catch (IOException ignored) {
            // Best-effort cleanup after a failed database insert
        }
    }

    public static boolean isSafeFilename(String filename) {
        return filename != null && SAFE_FILENAME.matcher(filename).matches();
    }

    public static String contentTypeFor(String filename) {
        if (filename == null) {
            return "application/octet-stream";
        }
        if (filename.endsWith(".jpg")) return "image/jpeg";
        if (filename.endsWith(".png")) return "image/png";
        if (filename.endsWith(".webp")) return "image/webp";
        if (filename.endsWith(".gif")) return "image/gif";
        return "application/octet-stream";
    }

    private static String detectExtension(byte[] h, int len) {
        // JPEG: FF D8 FF
        if (len >= 3
                && (h[0] & 0xFF) == 0xFF
                && (h[1] & 0xFF) == 0xD8
                && (h[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (len >= 8
                && (h[0] & 0xFF) == 0x89
                && h[1] == 0x50 && h[2] == 0x4E && h[3] == 0x47
                && h[4] == 0x0D && h[5] == 0x0A && h[6] == 0x1A && h[7] == 0x0A) {
            return "png";
        }
        // GIF: "GIF87a" or "GIF89a"
        if (len >= 6
                && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8'
                && (h[4] == '7' || h[4] == '9') && h[5] == 'a') {
            return "gif";
        }
        // WebP: "RIFF" ???? "WEBP"
        if (len >= 12
                && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') {
            return "webp";
        }
        return null;
    }
}
