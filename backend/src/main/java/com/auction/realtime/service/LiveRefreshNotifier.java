package com.auction.realtime.service;

import com.auction.realtime.dto.LiveRefreshEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.util.Set;

/**
 * Bắn tín hiệu refresh qua WebSocket STOMP tới các màn hình liên quan.
 *
 * - /topic/users/{userId}/refresh : người mua / người bán có đơn hoặc phiên bị ảnh hưởng.
 *   Nếu userId nằm trong bannedUserIds, màn hình đó sẽ tự chuyển về /login?banned=true.
 * - /topic/auctions/{auctionId}/refresh : màn hình chi tiết phiên đấu giá.
 * - /topic/auctions/refresh : danh sách phiên đấu giá / trang chủ / mặt hàng.
 * - /topic/orders/{orderId}/refresh : màn hình chi tiết đơn hàng.
 * - /topic/admin/refresh : màn hình quản trị đang mở.
 */
@Service
public class LiveRefreshNotifier {

    private static final Logger log = LoggerFactory.getLogger(LiveRefreshNotifier.class);

    private final SimpMessagingTemplate messagingTemplate;

    public LiveRefreshNotifier(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    public void broadcast(LiveRefreshEvent event) {
        if (event == null || event.isEmpty()) {
            return;
        }

        RefreshPayload payload = new RefreshPayload(
                event.getAuctionIds(), event.getOrderIds(), event.getBannedUserIds());

        try {
            for (Long auctionId : event.getAuctionIds()) {
                if (auctionId != null) {
                    messagingTemplate.convertAndSend("/topic/auctions/" + auctionId + "/refresh", payload);
                }
            }
            if (!event.getAuctionIds().isEmpty()) {
                messagingTemplate.convertAndSend("/topic/auctions/refresh", payload);
            }
            for (Long orderId : event.getOrderIds()) {
                if (orderId != null) {
                    messagingTemplate.convertAndSend("/topic/orders/" + orderId + "/refresh", payload);
                }
            }
            for (Long userId : event.getUserIds()) {
                if (userId != null) {
                    messagingTemplate.convertAndSend("/topic/users/" + userId + "/refresh", payload);
                }
            }
            messagingTemplate.convertAndSend("/topic/admin/refresh", payload);
        } catch (Exception e) {
            log.warn("Không thể gửi tín hiệu refresh realtime: {}", e.getMessage());
        }
    }

    /** Payload đơn giản, không phải Map để tránh nhầm với overload headers của SimpMessagingTemplate. */
    public static class RefreshPayload {
        private final String type = "REFRESH";
        private final long timestamp = System.currentTimeMillis();
        private final Set<Long> auctionIds;
        private final Set<Long> orderIds;
        private final Set<Long> bannedUserIds;

        public RefreshPayload(Set<Long> auctionIds, Set<Long> orderIds, Set<Long> bannedUserIds) {
            this.auctionIds = auctionIds;
            this.orderIds = orderIds;
            this.bannedUserIds = bannedUserIds;
        }

        public String getType() {
            return type;
        }

        public long getTimestamp() {
            return timestamp;
        }

        public Set<Long> getAuctionIds() {
            return auctionIds;
        }

        public Set<Long> getOrderIds() {
            return orderIds;
        }

        public Set<Long> getBannedUserIds() {
            return bannedUserIds;
        }
    }
}
