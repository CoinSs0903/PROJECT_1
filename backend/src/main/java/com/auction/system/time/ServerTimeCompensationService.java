package com.auction.system.time;

import com.auction.auction.entity.Auction;
import com.auction.auction.entity.AuctionStatus;
import com.auction.auction.repository.AuctionRepository;
import com.auction.order.entity.Order;
import com.auction.order.entity.OrderStatus;
import com.auction.order.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cộng bù thời gian khi server bị tắt (tắt bình thường bằng stop.bat hoặc crash/mất điện).
 *
 * <p>Nguyên tắc: coi khoảng thời gian server không hoạt động là "thời gian đóng băng".
 * Khi khởi động lại, mọi mốc thời hạn đang còn hiệu lực được dời tiến thêm đúng bằng
 * khoảng thời gian downtime, nhờ đó người dùng/phiên đấu giá/đơn hàng không bị mất
 * thời gian oan trong lúc server tắt.</p>
 *
 * <p>Các mốc được cộng bù:</p>
 * <ul>
 *   <li>Phiên DRAFT / PENDING_APPROVAL / SCHEDULED: {@code start_time} và {@code end_time}.</li>
 *   <li>Phiên ACTIVE: {@code end_time} (giữ nguyên {@code start_time} là mốc đã mở thực tế).</li>
 *   <li>Đơn AWAITING_PAYMENT: {@code payment_deadline}.</li>
 *   <li>Đơn SHIPPED / DELIVERED: {@code shipped_at} (để mốc tự động xác nhận sau 7 ngày được cộng bù).</li>
 *   <li>Đơn DISPUTED: {@code dispute_deadline}.</li>
 * </ul>
 * Các phiên/đơn đã kết thúc (terminal) và các mốc lịch sử (created_at, bid_time,
 * audit_logs.created_at, ...) không bị thay đổi.
 */
@Service
public class ServerTimeCompensationService {

    private static final Logger log = LoggerFactory.getLogger(ServerTimeCompensationService.class);

    private final AuctionRepository auctionRepository;
    private final OrderRepository orderRepository;
    private final ServerTimeStateStore stateStore;
    private final boolean enabled;
    /** Chỉ true sau khi bước cộng bù lúc khởi động đã chạy xong. */
    private final AtomicBoolean startupCompensationCompleted = new AtomicBoolean(false);

    @Autowired
    public ServerTimeCompensationService(
            AuctionRepository auctionRepository,
            OrderRepository orderRepository,
            @Value("${app.time-compensation.enabled:true}") boolean enabled,
            @Value("${app.time-compensation.state-file:}") String stateFile) {
        this(auctionRepository, orderRepository, createStateStore(stateFile), enabled);
    }

    /** Constructor dùng cho unit test. */
    ServerTimeCompensationService(
            AuctionRepository auctionRepository,
            OrderRepository orderRepository,
            ServerTimeStateStore stateStore,
            boolean enabled) {
        this.auctionRepository = auctionRepository;
        this.orderRepository = orderRepository;
        this.stateStore = stateStore;
        this.enabled = enabled;
    }

    public static Path resolveStateFilePath(String configuredPath) {
        if (configuredPath != null && !configuredPath.isBlank()) {
            return Paths.get(configuredPath.trim()).toAbsolutePath().normalize();
        }
        String env = System.getenv("AUCTION_TIME_STATE_FILE");
        if (env != null && !env.isBlank()) {
            return Paths.get(env.trim()).toAbsolutePath().normalize();
        }
        // Mặc định: source/backend -> ../../backups/time_state.txt (container/backups)
        Path cwd = Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        return cwd.resolve("..").resolve("..").resolve("backups").resolve("time_state.txt").normalize();
    }

    private static ServerTimeStateStore createStateStore(String configuredPath) {
        return new ServerTimeStateStore(resolveStateFilePath(configuredPath));
    }

    public boolean isEnabled() {
        return enabled;
    }

    public ServerTimeStateStore getStateStore() {
        return stateStore;
    }

    public boolean isStartupCompensationCompleted() {
        return startupCompensationCompleted.get();
    }

    public void markStartupCompensationCompleted() {
        startupCompensationCompleted.set(true);
    }

    /**
     * Đọc mốc last-seen đã lưu và cộng bù toàn bộ thời hạn đang hiệu lực theo downtime.
     * Không tự ghi đè file trạng thái ở đây; component bootstrap sẽ ghi sau khi transaction commit.
     */
    @Transactional
    public CompensationReport compensateOnStartup(Instant now) {
        if (!enabled) {
            return CompensationReport.disabled();
        }

        Optional<Instant> lastSeenOpt = stateStore.readLastSeen();
        if (lastSeenOpt.isEmpty()) {
            log.info("Chưa có mốc thời gian server trước đó ({}). Bỏ qua cộng bù downtime cho lần chạy đầu tiên.",
                    stateStore.getStateFile());
            return CompensationReport.firstRun(now);
        }

        Instant lastSeen = lastSeenOpt.get();
        Duration downtime = Duration.between(lastSeen, now);
        if (downtime.isNegative() || downtime.toMillis() <= 0) {
            log.info("Mốc thời gian trước ({}) không nhỏ hơn hiện tại ({}); không cộng bù (có thể đồng hồ hệ thống bị chỉnh lùi).",
                    lastSeen, now);
            return CompensationReport.noDowntime(lastSeen, now);
        }

        LocalDateTime localNow = LocalDateTime.now();
        int auctionsShifted = shiftOpenAuctions(downtime);
        int ordersShifted = shiftOpenOrders(downtime);

        log.info("Phát hiện server đã tắt {} giây (từ {} đến {}). Đã cộng bù thời gian cho {} phiên đấu giá và {} đơn hàng.",
                downtime.getSeconds(), lastSeen, now, auctionsShifted, ordersShifted);

        return CompensationReport.shifted(lastSeen, now, downtime, auctionsShifted, ordersShifted);
    }

    private int shiftOpenAuctions(Duration downtime) {
        List<Auction> toSave = new ArrayList<>();
        for (Auction auction : auctionRepository.findAll()) {
            AuctionStatus status = auction.getStatus();
            if (status == null) {
                continue;
            }
            boolean changed = false;
            switch (status) {
                case DRAFT, PENDING_APPROVAL, SCHEDULED -> {
                    if (auction.getStartTime() != null) {
                        auction.setStartTime(auction.getStartTime().plus(downtime));
                        changed = true;
                    }
                    if (auction.getEndTime() != null) {
                        auction.setEndTime(auction.getEndTime().plus(downtime));
                        changed = true;
                    }
                }
                case ACTIVE -> {
                    if (auction.getEndTime() != null) {
                        auction.setEndTime(auction.getEndTime().plus(downtime));
                        changed = true;
                    }
                }
                default -> {
                    // Các trạng thái đã kết thúc (ENDED_SOLD, ENDED_UNSOLD, CANCELED, REJECTED):
                    // giữ nguyên làm dữ liệu lịch sử.
                }
            }
            if (changed) {
                toSave.add(auction);
            }
        }
        if (!toSave.isEmpty()) {
            auctionRepository.saveAll(toSave);
        }
        return toSave.size();
    }

    private int shiftOpenOrders(Duration downtime) {
        List<Order> toSave = new ArrayList<>();
        for (Order order : orderRepository.findAll()) {
            OrderStatus status = order.getStatus();
            if (status == null) {
                continue;
            }
            boolean changed = false;
            switch (status) {
                case AWAITING_PAYMENT -> {
                    if (order.getPaymentDeadline() != null) {
                        order.setPaymentDeadline(order.getPaymentDeadline().plus(downtime));
                        changed = true;
                    }
                }
                case SHIPPED, DELIVERED -> {
                    if (order.getShippedAt() != null) {
                        order.setShippedAt(order.getShippedAt().plus(downtime));
                        changed = true;
                    }
                }
                case DISPUTED -> {
                    if (order.getDisputeDeadline() != null) {
                        order.setDisputeDeadline(order.getDisputeDeadline().plus(downtime));
                        changed = true;
                    }
                }
                default -> {
                    // PAID / COMPLETED / REFUNDED / CANCELLED_UNPAID: không còn thời hạn chờ xử lý.
                }
            }
            if (changed) {
                toSave.add(order);
            }
        }
        if (!toSave.isEmpty()) {
            orderRepository.saveAll(toSave);
        }
        return toSave.size();
    }

    public void recordHeartbeat(Instant now) {
        if (!enabled) {
            return;
        }
        stateStore.writeLastSeen(now);
    }

    /** Kết quả một lần cộng bù thời gian lúc khởi động. */
    public static class CompensationReport {
        private final boolean enabled;
        private final boolean firstRun;
        private final Instant lastSeen;
        private final Instant startedAt;
        private final Duration downtime;
        private final int auctionsShifted;
        private final int ordersShifted;

        private CompensationReport(boolean enabled, boolean firstRun, Instant lastSeen, Instant startedAt,
                                   Duration downtime, int auctionsShifted, int ordersShifted) {
            this.enabled = enabled;
            this.firstRun = firstRun;
            this.lastSeen = lastSeen;
            this.startedAt = startedAt;
            this.downtime = downtime;
            this.auctionsShifted = auctionsShifted;
            this.ordersShifted = ordersShifted;
        }

        static CompensationReport disabled() {
            return new CompensationReport(false, false, null, null, Duration.ZERO, 0, 0);
        }

        static CompensationReport firstRun(Instant now) {
            return new CompensationReport(true, true, null, now, Duration.ZERO, 0, 0);
        }

        static CompensationReport noDowntime(Instant lastSeen, Instant now) {
            return new CompensationReport(true, false, lastSeen, now, Duration.ZERO, 0, 0);
        }

        static CompensationReport shifted(Instant lastSeen, Instant now, Duration downtime,
                                          int auctionsShifted, int ordersShifted) {
            return new CompensationReport(true, false, lastSeen, now, downtime, auctionsShifted, ordersShifted);
        }

        public boolean isEnabled() { return enabled; }
        public boolean isFirstRun() { return firstRun; }
        public Instant getLastSeen() { return lastSeen; }
        public Instant getStartedAt() { return startedAt; }
        public Duration getDowntime() { return downtime; }
        public int getAuctionsShifted() { return auctionsShifted; }
        public int getOrdersShifted() { return ordersShifted; }
        public boolean isShifted() { return enabled && !firstRun && !downtime.isZero(); }
    }
}
