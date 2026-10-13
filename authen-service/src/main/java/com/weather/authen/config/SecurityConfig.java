package com.weather.authen.config;

import com.weather.authen.security.AdminAuthorizationManager;
import com.weather.authen.security.OAuth2LoginFailureHandler;
import com.weather.authen.security.OAuth2LoginSuccessHandler;
import com.weather.authen.security.RestAccessDeniedHandler;
import com.weather.authen.security.RestAuthenticationEntryPoint;
import com.weather.security.jwt.JwtAuthenticationFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    public static final String AUTH_BASE = "/api/v1/auth";
    /** API quản trị: chỉ ADMIN đang hoạt động (AdminAuthorizationManager). */
    public static final String ADMIN_BASE = AUTH_BASE + "/admin";
    public static final String OAUTH2_AUTHORIZATION_BASE = AUTH_BASE + "/oauth2/authorization";
    public static final String OAUTH2_CALLBACK_BASE = AUTH_BASE + "/login/oauth2/code/*";

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtAuthenticationFilter jwtAuthenticationFilter,
                                                   RestAuthenticationEntryPoint entryPoint,
                                                   RestAccessDeniedHandler accessDeniedHandler,
                                                   AdminAuthorizationManager adminAuthorizationManager,
                                                   OAuth2LoginSuccessHandler successHandler,
                                                   OAuth2LoginFailureHandler failureHandler) throws Exception {
        http
                // API stateless dùng Bearer token nên không cần CSRF; CORS do api-gateway xử lý.
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                // Session chỉ được tạo trong luồng OAuth2 (lưu state/nonce), bị hủy ngay sau khi xong.
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .authorizeHttpRequests(auth -> auth
                        // api-gateway để /api/v1/auth/** public nên authen-service tự bảo vệ API quản trị.
                        .requestMatchers(ADMIN_BASE + "/**").access(adminAuthorizationManager)
                        .requestMatchers(
                                AUTH_BASE + "/register",
                                AUTH_BASE + "/login",
                                AUTH_BASE + "/refresh",
                                AUTH_BASE + "/logout",
                                AUTH_BASE + "/providers",
                                AUTH_BASE + "/otp/**",
                                AUTH_BASE + "/oauth2/**",
                                AUTH_BASE + "/login/oauth2/**",
                                "/actuator/health",
                                "/error"
                        ).permitAll()
                        .anyRequest().authenticated())
                .oauth2Login(oauth -> oauth
                        .authorizationEndpoint(a -> a.baseUri(OAUTH2_AUTHORIZATION_BASE))
                        .redirectionEndpoint(r -> r.baseUri(OAUTH2_CALLBACK_BASE))
                        .successHandler(successHandler)
                        .failureHandler(failureHandler))
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint).accessDeniedHandler(accessDeniedHandler))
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

    @Bean
    public PasswordEncoder passwordEncoder(AppProperties appProperties) {
        return new BCryptPasswordEncoder(appProperties.getAuth().getBcryptStrength());
    }
}
