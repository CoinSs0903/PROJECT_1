package com.auction.user.security;

import com.auction.user.entity.User;
import com.auction.user.entity.UserStatus;
import com.auction.user.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Lớp bảo vệ bổ sung: mọi request của tài khoản đã bị BANNED đều bị đăng xuất
 * ngay lập tức, kể cả khi phiên cũ chưa kịp bị hủy từ UserSessionRegistry
 * (ví dụ trạng thái bị đổi trực tiếp trong DB).
 */
public class BannedUserSessionFilter extends OncePerRequestFilter {

    private final UserRepository userRepository;

    public BannedUserSessionFilter(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()
                && !(auth instanceof AnonymousAuthenticationToken)
                && auth.getPrincipal() instanceof CustomUserDetails userDetails) {
            User user = userRepository.findById(userDetails.getId()).orElse(null);
            if (user == null || user.getStatus() == UserStatus.BANNED) {
                new SecurityContextLogoutHandler().logout(request, response, auth);
                if (isApiRequest(request)) {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write(
                            "{\"success\":false,\"message\":\"Tài khoản của bạn đã bị khóa vĩnh viễn và đã được đăng xuất.\"}");
                } else {
                    response.sendRedirect(request.getContextPath() + "/login?banned=true");
                }
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private boolean isApiRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        boolean apiPath = contextPath == null || contextPath.isEmpty()
                ? uri.startsWith("/api/")
                : uri.startsWith(contextPath + "/api/");
        boolean wantsJson = "XMLHttpRequest".equalsIgnoreCase(request.getHeader("X-Requested-With"))
                || (request.getHeader("Accept") != null && request.getHeader("Accept").contains("application/json"));
        return apiPath || wantsJson;
    }
}
