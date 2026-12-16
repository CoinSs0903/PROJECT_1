package com.auction.common.config;

import com.auction.common.dto.ApiResponse;
import com.auction.common.service.FileStorageService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@RestController
public class WebMvcConfig {

    private final FileStorageService fileStorageService;

    public WebMvcConfig(FileStorageService fileStorageService) {
        this.fileStorageService = fileStorageService;
    }

    @PostMapping(value = "/api/uploads/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<List<String>>> uploadImages(@RequestParam("files") List<MultipartFile> files) {
        List<String> urls = new ArrayList<>();
        if (files != null) {
            for (MultipartFile f : files) {
                if (f != null && !f.isEmpty()) {
                    urls.add(fileStorageService.storeImage(f));
                }
            }
        }
        if (urls.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error(com.auction.common.exception.ErrorCode.BAD_REQUEST, "Không có file ảnh hợp lệ nào được chọn."));
        }
        return ResponseEntity.ok(ApiResponse.ok("Tải ảnh lên thành công", urls));
    }

    @GetMapping("/uploads/{filename:.+}")
    public ResponseEntity<byte[]> serveUploadedImage(@PathVariable("filename") String filename) throws IOException {
        Optional<Path> fileOpt = fileStorageService.resolveExistingImage(filename);
        if (fileOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Path file = fileOpt.get();
        byte[] bytes = Files.readAllBytes(file);
        MediaType mediaType = MediaType.parseMediaType(fileStorageService.detectMimeType(file));
        return ResponseEntity.ok()
                .contentType(mediaType)
                .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePublic())
                .body(bytes);
    }
}
