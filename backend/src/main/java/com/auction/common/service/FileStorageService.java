package com.auction.common.service;

import com.auction.common.exception.AppException;
import com.auction.common.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class FileStorageService {

    private static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            ".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp"
    );

    private static final Set<String> BLOCKED_EXTENSIONS = Set.of(
            ".exe", ".bat", ".cmd", ".com", ".scr", ".msi", ".dll", ".jar",
            ".sh", ".ps1", ".vbs", ".js", ".html", ".htm", ".php", ".jsp", ".svg"
    );

    private final Path uploadRoot;

    public FileStorageService(@Value("${app.upload.dir:uploads}") String uploadDir) {
        Path base = Paths.get(uploadDir);
        if (!base.isAbsolute() && Files.isDirectory(Paths.get("backend"))) {
            base = Paths.get("backend").resolve(uploadDir);
        }
        this.uploadRoot = base.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.uploadRoot);
        } catch (IOException e) {
            throw new IllegalStateException("Không thể khởi tạo thư mục lưu ảnh: " + this.uploadRoot, e);
        }
    }

    public Path getUploadRoot() {
        return uploadRoot;
    }

    public String storeImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new AppException(ErrorCode.BAD_REQUEST, "File ảnh trống hoặc không hợp lệ.");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Dung lượng ảnh vượt quá giới hạn 10MB.");
        }

        String originalName = file.getOriginalFilename();
        String originalExt = originalName != null && originalName.contains(".")
                ? originalName.substring(originalName.lastIndexOf('.')).toLowerCase(Locale.ROOT)
                : "";
        if (BLOCKED_EXTENSIONS.contains(originalExt)) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Chỉ cho phép tải lên định dạng file hình ảnh (JPG, PNG, WEBP, GIF, BMP).");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new AppException(ErrorCode.INTERNAL_SERVER_ERROR, "Không thể đọc file ảnh tải lên: " + e.getMessage());
        }

        String detectedExt = detectImageExtension(bytes);
        if (detectedExt == null) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Nội dung file không phải là hình ảnh hợp lệ (chỉ chấp nhận JPG, PNG, WEBP, GIF, BMP).");
        }

        String savedFileName = UUID.randomUUID() + detectedExt;
        Path destination = this.uploadRoot.resolve(savedFileName).normalize();
        if (!destination.startsWith(this.uploadRoot)) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Đường dẫn lưu file không hợp lệ.");
        }

        try {
            Files.createDirectories(this.uploadRoot);
            Files.write(destination, bytes);
        } catch (IOException e) {
            throw new AppException(ErrorCode.INTERNAL_SERVER_ERROR, "Không thể lưu ảnh tải lên: " + e.getMessage());
        }

        return "/uploads/" + savedFileName;
    }

    private String detectImageExtension(byte[] b) {
        if (b == null || b.length < 4) return null;
        // JPEG: FF D8 FF
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return ".jpg";
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47
                && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) return ".png";
        // GIF: GIF87a / GIF89a
        if (b.length >= 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8'
                && (b[4] == '7' || b[4] == '9') && b[5] == 'a') return ".gif";
        // BMP: BM
        if (b[0] == 'B' && b[1] == 'M') return ".bmp";
        // WEBP: RIFF....WEBP
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return ".webp";
        return null;
    }

    public Optional<Path> resolveExistingImage(String filename) {
        if (filename == null || filename.isBlank() || filename.contains("..") || filename.contains("/") || filename.contains("\\")) {
            return Optional.empty();
        }
        Path target = this.uploadRoot.resolve(filename).normalize();
        if (!target.startsWith(this.uploadRoot) || !Files.isRegularFile(target)) {
            return Optional.empty();
        }
        return Optional.of(target);
    }

    public String detectMimeType(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".webp")) return "image/webp";
        if (name.endsWith(".gif")) return "image/gif";
        if (name.endsWith(".bmp")) return "image/bmp";
        return "image/jpeg";
    }
}
