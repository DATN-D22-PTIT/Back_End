package com.weather.service2.config;

import com.weather.service2.constant.ApiPaths;
import com.weather.service2.constant.Roles;
import com.weather.service2.security.RestAccessDeniedHandler;
import com.weather.service2.security.RestAuthenticationEntryPoint;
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
 * Bảo mật của service2: endpoint công khai (resolve/search/detail/dự báo) cho khách; /locations/recent yêu cầu đăng nhập (JWT)
 * và job nội bộ /internal/jobs/** chỉ ADMIN - phân quyền ở tầng BE, không dựa vào UI. Lỗi: thiếu / sai token -> 401
 * error.unauthorized, token hết hạn -> 403 auth.token.expired, sai vai trò -> 403 error.forbidden.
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
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(ApiPaths.INTERNAL_JOBS, ApiPaths.INTERNAL_JOBS + "/**").hasRole(Roles.ADMIN)
                        // /current là tùy chọn (chưa đăng nhập -> 204); /recent bắt buộc đăng nhập (BA §8).
                        .requestMatchers(ApiPaths.LOCATIONS + "/recent", ApiPaths.LOCATIONS + "/recent/**").authenticated()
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
