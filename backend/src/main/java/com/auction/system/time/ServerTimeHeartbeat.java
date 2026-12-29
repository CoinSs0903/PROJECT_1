package com.auction.system.time;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Ghi nhận định kỳ "server còn sống" ra file trạng thái.
 *
 * <p>Khi server bị tắt đột ngột (crash, mất điện, kill tiến trình), mốc ghi cuối cùng
 * trong file chính là thời điểm server còn hoạt động gần nhất. Lần khởi động sau sẽ
 * dùng mốc đó để tính thời gian downtime cần cộng bù. Sai số tối đa bằng chu kỳ heartbeat
 * (mặc định 5 giây, cấu hình qua {@code app.time-compensation.heartbeat-ms}).</p>
 */
@Component
public class ServerTimeHeartbeat {

    private final ServerTimeCompensationService compensationService;

    public ServerTimeHeartbeat(ServerTimeCompensationService compensationService) {
        this.compensationService = compensationService;
    }

    @Scheduled(
            fixedDelayString = "${app.time-compensation.heartbeat-ms:5000}",
            initialDelayString = "${app.time-compensation.heartbeat-ms:5000}")
    public void heartbeat() {
        if (!compensationService.isEnabled()) {
            return;
        }
        // Không ghi đè mốc last-seen cũ trước khi bước cộng bù lúc khởi động hoàn tất.
        if (!compensationService.isStartupCompensationCompleted()) {
            return;
        }
        compensationService.recordHeartbeat(Instant.now());
    }
}
