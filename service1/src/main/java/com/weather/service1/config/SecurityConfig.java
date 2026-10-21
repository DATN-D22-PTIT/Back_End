package com.weather.service1.config;

import com.weather.service1.constant.ApiPaths;
import com.weather.service1.constant.Roles;
import com.weather.service1.security.RestAccessDeniedHandler;
import com.weather.service1.security.RestAuthenticationEntryPoint;
import com.weather.security.jwt.JwtAuthenticationFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Bảo mật của service1: định danh người dùng lấy từ access token (Authorization: Bearer, giải mã bằng security-common),
 * KHÔNG tin header X-User-Id / X-User-Roles do client gửi. Bản đồ / địa lý / cảnh báo public (token tùy chọn: có token hợp lệ
 * thì dùng định danh, không có hoặc token sai thì coi là khách); thông báo, tùy chọn cá nhân, địa điểm yêu thích bắt buộc đăng
 * nhập; thông báo hệ thống và job nội bộ /internal/** chỉ ADMIN. Lỗi: thiếu / sai token -> 401 error.unauthorized, token hết
 * hạn -> 403 auth.token.expired, sai vai trò -> 403 error.forbidden.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtAuthenticationFilter jwtAuthenticationFilter,
                                                   RestAuthenticationEntryPoint entryPoint,
                                                   RestAccessDeniedHandler accessDeniedHandler) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(ApiPaths.INTERNAL_JOBS, ApiPaths.INTERNAL_JOBS + "/**").hasRole(Roles.ADMIN)
                        .requestMatchers(ApiPaths.NOTIFICATIONS + ApiPaths.NOTIFICATIONS_BROADCAST,
                                ApiPaths.NOTIFICATIONS + ApiPaths.NOTIFICATIONS_BROADCASTS).hasRole(Roles.ADMIN)
                        .requestMatchers(ApiPaths.NOTIFICATIONS, ApiPaths.NOTIFICATIONS + "/**").authenticated()
                        .requestMatchers(ApiPaths.PREFERENCES, ApiPaths.PREFERENCES + "/**").authenticated()
                        .requestMatchers(ApiPaths.GEO + ApiPaths.GEO_FAVORITES, ApiPaths.GEO + ApiPaths.GEO_FAVORITES + "/**")
                        .authenticated()
                        .anyRequest().permitAll())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /** Filter JWT chỉ chạy trong Security chain, không đăng ký lại ở servlet container. */
    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterRegistration(JwtAuthenticationFilter filter) {
        FilterRegistrationBean<JwtAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
}
