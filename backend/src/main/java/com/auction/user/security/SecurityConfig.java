package com.auction.user.security;

import com.auction.user.repository.UserRepository;
import org.springframework.boot.web.servlet.ServletListenerRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authConfig) throws Exception {
        return authConfig.getAuthenticationManager();
    }

    @Bean
    public ServletListenerRegistrationBean<UserSessionListener> userSessionListenerRegistration(
            UserSessionListener userSessionListener) {
        return new ServletListenerRegistrationBean<>(userSessionListener);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   UserRepository userRepository,
                                                   UserSessionRegistry userSessionRegistry) throws Exception {
        http
            .addFilterBefore(new BannedUserSessionFilter(userRepository), AuthorizationFilter.class)
            .csrf(csrf -> csrf
                // disable csrf for api or let standard csrf protect form
                .ignoringRequestMatchers("/api/**", "/ws-auction/**")
            )
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(
                    "/",
                    "/auctions",
                    "/auctions/{id:[0-9]+}",
                    "/login",
                    "/register",
                    "/api/auth/**",
                    "/error",
                    "/css/**",
                    "/js/**",
                    "/images/**",
                    "/uploads/**",
                    "/ws-auction/**",
                    "/api/categories/**",
                    "/api/auctions/**",
                    // Health check cong khai cho Load Balancer / giam sat (chi tra trang thai server + MySQL)
                    "/actuator/health",
                    "/actuator/health/**",
                    "/actuator/info"
                ).permitAll()
                .requestMatchers("/admin/**", "/api/admin/**").hasRole("ADMIN")
                .anyRequest().authenticated()
            )
            .formLogin(form -> form
                .loginPage("/login")
                .loginProcessingUrl("/login")
                .successHandler((request, response, authentication) -> {
                    if (authentication.getPrincipal() instanceof CustomUserDetails userDetails) {
                        userSessionRegistry.register(userDetails.getId(), request.getSession());
                    }
                    boolean isAdmin = authentication.getAuthorities().stream()
                            .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
                    response.sendRedirect(request.getContextPath() + (isAdmin ? "/admin" : "/"));
                })
                .failureUrl("/login?error=true")
                .permitAll()
            )
            .logout(logout -> logout
                .logoutUrl("/logout")
                .logoutSuccessUrl("/login?logout=true")
                .invalidateHttpSession(true)
                .deleteCookies("JSESSIONID")
                .permitAll()
            );

        return http.build();
    }
}

