package com.auction.user.security;

import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionListener;
import org.springframework.stereotype.Component;

/**
 * Dọn dẹp khỏi UserSessionRegistry khi phiên hết hạn / bị đăng xuất / bị hủy.
 */
@Component
public class UserSessionListener implements HttpSessionListener {

    private final UserSessionRegistry userSessionRegistry;

    public UserSessionListener(UserSessionRegistry userSessionRegistry) {
        this.userSessionRegistry = userSessionRegistry;
    }

    @Override
    public void sessionDestroyed(HttpSessionEvent se) {
        Object userId = se.getSession().getAttribute(UserSessionRegistry.SESSION_USER_ID_ATTR);
        if (userId instanceof Long id) {
            userSessionRegistry.unregister(id, se.getSession());
        }
    }
}
