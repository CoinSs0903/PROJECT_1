package com.auction.realtime.listener;

import com.auction.realtime.dto.LiveRefreshEvent;
import com.auction.realtime.service.LiveRefreshNotifier;
import com.auction.user.security.UserSessionRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Chỉ phát tín hiệu refresh SAU KHI transaction commit thành công,
 * tránh việc trình duyệt reload khi dữ liệu mới chưa thực sự được ghi vào DB.
 *
 * Với tài khoản vừa bị khóa: gửi tín hiệu trước để màn hình đang mở lập tức
 * chuyển về trang đăng nhập, sau đó mới hủy toàn bộ HttpSession.
 */
@Component
public class LiveRefreshEventListener {

    private final LiveRefreshNotifier liveRefreshNotifier;
    private final UserSessionRegistry userSessionRegistry;

    public LiveRefreshEventListener(LiveRefreshNotifier liveRefreshNotifier,
                                    UserSessionRegistry userSessionRegistry) {
        this.liveRefreshNotifier = liveRefreshNotifier;
        this.userSessionRegistry = userSessionRegistry;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onLiveRefresh(LiveRefreshEvent event) {
        liveRefreshNotifier.broadcast(event);
        if (event.getBannedUserIds() != null) {
            for (Long userId : event.getBannedUserIds()) {
                userSessionRegistry.invalidateAll(userId);
            }
        }
    }
}
