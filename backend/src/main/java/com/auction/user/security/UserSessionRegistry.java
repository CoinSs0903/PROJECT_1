package com.auction.user.security;

import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Theo dõi các HttpSession đang đăng nhập của từng người dùng để có thể
 * hủy phiên ngay lập tức khi tài khoản bị khóa vĩnh viễn (BANNED).
 */
@Component
public class UserSessionRegistry {

    public static final String SESSION_USER_ID_ATTR = "AUCTION_LOGGED_IN_USER_ID";

    private final Map<Long, Set<HttpSession>> sessionsByUser = new ConcurrentHashMap<>();

    public void register(Long userId, HttpSession session) {
        if (userId == null || session == null) {
            return;
        }
        session.setAttribute(SESSION_USER_ID_ATTR, userId);
        sessionsByUser.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet()).add(session);
    }

    public void unregister(Long userId, HttpSession session) {
        if (userId == null || session == null) {
            return;
        }
        sessionsByUser.computeIfPresent(userId, (k, sessions) -> {
            sessions.remove(session);
            return sessions.isEmpty() ? null : sessions;
        });
    }

    /**
     * Hủy toàn bộ phiên đăng nhập của người dùng. Người dùng sẽ bị văng ra ngay
     * và lần request kế tiếp buộc phải đăng nhập lại.
     */
    public void invalidateAll(Long userId) {
        if (userId == null) {
            return;
        }
        Set<HttpSession> sessions = sessionsByUser.remove(userId);
        if (sessions == null) {
            return;
        }
        for (HttpSession session : sessions) {
            try {
                session.invalidate();
            } catch (IllegalStateException ignored) {
                // Phiên đã hết hạn hoặc đã bị hủy trước đó
            }
        }
    }
}
