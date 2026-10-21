package com.weather.simulation.config;

import com.weather.security.jwt.JwtAuthenticationFilter;
import com.weather.simulation.constant.ApiPaths;
import com.weather.simulation.constant.Roles;
import com.weather.simulation.security.RestAccessDeniedHandler;
import com.weather.simulation.security.RestAuthenticationEntryPoint;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Bảo mật của simulation-service (phân quyền ở tầng BE, không dựa vào UI):
 * <ul>
 *     <li>/api/v1/simulation/** (Module 3): RESEARCHER hoặc ADMIN.</li>
 *     <li>/api/v1/data/exports/** (UC5.3): RESEARCHER hoặc ADMIN (đọc và tạo).</li>
 *     <li>/api/v1/data/** còn lại (Module 5): GET cho RESEARCHER / ADMIN, thao tác ghi chỉ ADMIN.</li>
 * </ul>
 * Thiếu / sai token -> 401, token hết hạn -> 403 auth.token.expired, sai vai trò -> 403 error.forbidden.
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
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/error", "/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers(ApiPaths.SIMULATION, ApiPaths.SIMULATION + "/**")
                        .hasAnyRole(Roles.RESEARCHER, Roles.ADMIN)
                        .requestMatchers(ApiPaths.EXPORTS, ApiPaths.EXPORTS + "/**")
                        .hasAnyRole(Roles.RESEARCHER, Roles.ADMIN)
                        .requestMatchers(HttpMethod.GET, ApiPaths.DATA + "/**").hasAnyRole(Roles.RESEARCHER, Roles.ADMIN)
                        .requestMatchers(ApiPaths.DATA + "/**").hasRole(Roles.ADMIN)
                        .anyRequest().authenticated())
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
