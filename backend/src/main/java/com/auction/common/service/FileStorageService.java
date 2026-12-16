package com.auction.common.service;

import com.auction.common.exception.AppException;
import com.auction.common.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class FileStorageService {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            ".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp"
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

        String contentType = file.getContentType();
        String originalName = file.getOriginalFilename();
        String ext = extractExtension(originalName, contentType);

        boolean validMime = contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("image/");
        if (!validMime && !ALLOWED_EXTENSIONS.contains(ext)) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Chỉ cho phép tải lên định dạng file hình ảnh (JPG, PNG, WEBP, GIF, BMP).");
        }
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            ext = ".jpg";
        }

        String savedFileName = UUID.randomUUID() + ext;
        Path destination = this.uploadRoot.resolve(savedFileName).normalize();
        if (!destination.startsWith(this.uploadRoot)) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Đường dẫn lưu file không hợp lệ.");
        }

        try {
            Files.createDirectories(this.uploadRoot);
            try (InputStream inputStream = file.getInputStream()) {
                Files.copy(inputStream, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new AppException(ErrorCode.INTERNAL_SERVER_ERROR, "Không thể lưu ảnh tải lên: " + e.getMessage());
        }

        return "/uploads/" + savedFileName;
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

    private String extractExtension(String filename, String contentType) {
        if (filename != null) {
            int dotIndex = filename.lastIndexOf('.');
            if (dotIndex >= 0 && dotIndex < filename.length() - 1) {
                return filename.substring(dotIndex).toLowerCase(Locale.ROOT);
            }
        }
        if (contentType != null) {
            String lower = contentType.toLowerCase(Locale.ROOT);
            if (lower.contains("png")) return ".png";
            if (lower.contains("webp")) return ".webp";
            if (lower.contains("gif")) return ".gif";
            if (lower.contains("bmp")) return ".bmp";
        }
        return ".jpg";
    }
}
