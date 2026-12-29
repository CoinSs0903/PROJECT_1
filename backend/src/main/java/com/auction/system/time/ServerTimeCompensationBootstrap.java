package com.auction.system.time;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Chạy ngay sau khi tất cả bean được khởi tạo và trước khi các tác vụ @Scheduled
 * (AuctionScheduler, ...) bắt đầu tick. Nhờ vậy dữ liệu thời gian được cộng bù trước
 * khi scheduler quét và đóng nhầm phiên/đơn đã hết hạn trong lúc server tắt.
 */
@Component
public class ServerTimeCompensationBootstrap implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(ServerTimeCompensationBootstrap.class);

    private final ServerTimeCompensationService compensationService;

    public ServerTimeCompensationBootstrap(ServerTimeCompensationService compensationService) {
        this.compensationService = compensationService;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (!compensationService.isEnabled()) {
            log.info("Cơ chế cộng bù thời gian downtime đang TẮT (app.time-compensation.enabled=false).");
            compensationService.markStartupCompensationCompleted();
            return;
        }

        Instant now = Instant.now();
        try {
            var report = compensationService.compensateOnStartup(now);
            // Ghi mốc last-seen mới SAU khi transaction cộng bù đã commit thành công.
            compensationService.recordHeartbeat(now);
            if (report.isShifted()) {
                log.info("Cộng bù thời gian downtime hoàn tất: +{} giây cho {} phiên, {} đơn. File trạng thái: {}",
                        report.getDowntime().getSeconds(),
                        report.getAuctionsShifted(),
                        report.getOrdersShifted(),
                        compensationService.getStateStore().getStateFile());
            } else if (!report.isFirstRun()) {
                log.info("Không có downtime cần cộng bù. File trạng thái: {}",
                        compensationService.getStateStore().getStateFile());
            }
        } catch (Exception e) {
            // Không ghi đè file last-seen nếu cộng bù thất bại để lần khởi động sau còn thử lại.
            log.error("Lỗi khi cộng bù thời gian downtime lúc khởi động: {}", e.getMessage(), e);
        } finally {
            compensationService.markStartupCompensationCompleted();
        }
    }
}
