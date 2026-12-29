package com.auction.system.time;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Optional;

/**
 * Lưu mốc "server còn sống gần nhất" (last seen) ra file nằm ngoài database.
 *
 * <p>Lý do đặt ngoài database: khi server crash, startup_check.bat có thể khôi phục
 * latest.sql (có thể cũ tới 3 giờ). Nếu mốc thời gian nằm trong DB thì sẽ bị rollback
 * theo, dẫn tới tính sai thời gian downtime. File này không bị ảnh hưởng bởi restore.</p>
 *
 * <p>Định dạng file rất đơn giản: một dòng chứa số mili-giây epoch UTC
 * (cùng định dạng mà shutdown_backup.bat ghi khi tắt server bình thường).</p>
 */
public class ServerTimeStateStore {

    private static final Logger log = LoggerFactory.getLogger(ServerTimeStateStore.class);

    private final Path stateFile;

    public ServerTimeStateStore(Path stateFile) {
        this.stateFile = stateFile;
    }

    public Path getStateFile() {
        return stateFile;
    }

    /**
     * Đọc mốc last-seen. Trả về empty nếu file chưa tồn tại hoặc nội dung không hợp lệ.
     * Không ném exception để việc khởi động server không bị chặn bởi file lỗi.
     */
    public Optional<Instant> readLastSeen() {
        try {
            if (!Files.exists(stateFile)) {
                return Optional.empty();
            }
            String raw = Files.readString(stateFile, StandardCharsets.UTF_8).trim();
            if (raw.isEmpty()) {
                return Optional.empty();
            }
            // Lấy dòng đầu tiên (chịu được file có BOM hoặc xuống dòng thừa)
            String firstLine = raw.split("\\R", 2)[0].trim();
            if (!firstLine.isEmpty() && firstLine.charAt(0) == '\uFEFF') {
                firstLine = firstLine.substring(1).trim();
            }
            long epochMs = Long.parseLong(firstLine);
            return Optional.of(Instant.ofEpochMilli(epochMs));
        } catch (Exception e) {
            log.warn("Không đọc được mốc thời gian server từ {}: {}", stateFile, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Ghi đè mốc last-seen hiện tại (epoch millis). Ghi qua file tạm rồi move để
     * tránh file bị cắt ngang nếu tiến trình/ máy bị ngắt đúng lúc đang ghi.
     */
    public void writeLastSeen(Instant instant) {
        try {
            Path parent = stateFile.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = stateFile.resolveSibling(stateFile.getFileName().toString() + ".tmp");
            Files.writeString(tmp, Long.toString(instant.toEpochMilli()),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            try {
                Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("Không ghi được mốc thời gian server vào {}: {}", stateFile, e.getMessage());
        }
    }
}
