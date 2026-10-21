package com.weather.authen.service.impl;

import com.weather.authen.config.AppProperties;
import com.weather.authen.constant.TimeZones;
import com.weather.authen.dto.response.AuditLogResponse;
import com.weather.authen.dto.response.PageResponse;
import com.weather.authen.mapper.AuditLogMapper;
import com.weather.authen.model.AuditAction;
import com.weather.authen.model.AuditEvent;
import com.weather.authen.model.AuditLog;
import com.weather.authen.model.AuditResult;
import com.weather.authen.model.User;
import com.weather.authen.repository.AuditLogRepository;
import com.weather.authen.repository.AuditLogRepositoryCustom.AuditLogFilter;
import com.weather.authen.repository.UserRepository;
import com.weather.authen.service.AuditLogService;
import com.weather.authen.util.PagingUtils;
import com.weather.authen.util.RequestUtils;
import com.weather.authen.util.TimeUtils;
import com.weather.commons.exception.AppException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * Ghi và tra cứu nhật ký thao tác (audit_logs).
 * <p>
 * Ghi đồng bộ trong luồng của request (chèn một document), IP / User-Agent lấy từ request hiện tại qua
 * RequestContextHolder (có cả trong OAuth2 handler vì RequestContextFilter chạy trước Spring Security).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditLogServiceImpl implements AuditLogService {

    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;
    private final AuditLogMapper auditLogMapper;
    private final AppProperties appProperties;

    @Override
    public void record(AuditEvent event) {
        try {
            HttpServletRequest request = currentRequest();
            String ip = request != null ? RequestUtils.clientIp(request) : null;
            String userAgent = request != null
                    ? RequestUtils.userAgent(request, appProperties.getAudit().getMaxUserAgentLength())
                    : null;
            auditLogRepository.insert(auditLogMapper.toNewLog(event, resolveUserName(event), ip, userAgent,
                    Instant.now()));
        } catch (RuntimeException e) {
            // Ghi nhật ký lỗi không được làm hỏng nghiệp vụ (đăng nhập, khóa tài khoản...): chỉ ghi log.
            log.warn("Không ghi được nhật ký {} {} userId={}: {}", event.action(), event.result(), event.userId(),
                    e.toString());
        }
    }

    private String resolveUserName(AuditEvent event) {
        if (event.userName() != null || event.userId() == null) {
            return event.userName();
        }
        return userRepository.findNameById(event.userId()).map(User::getFullName).orElse(null);
    }

    private static HttpServletRequest currentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest() : null;
    }

    @Override
    public PageResponse<AuditLogResponse> search(AuditAction action, AuditResult result, String userId, String q,
                                                 String from, String to, int page, Integer size) {
        AppProperties.Admin cfg = appProperties.getAdmin();
        Instant fromInstant = parseBound(from, false);
        Instant toInstant = parseBound(to, true);
        if (fromInstant != null && toInstant != null && fromInstant.isAfter(toInstant)) {
            throw AppException.badRequest("admin.date.range");
        }
        String query = StringUtils.hasText(q) ? truncate(q.trim(), cfg.getMaxQueryLength()) : null;

        int pageNumber = PagingUtils.page(page);
        int pageSize = PagingUtils.size(size, cfg.getDefaultPageSize(), cfg.getMaxPageSize());
        Page<AuditLog> found = auditLogRepository.search(
                new AuditLogFilter(action, result, userId, query, fromInstant, toInstant),
                PageRequest.of(pageNumber, pageSize));
        return new PageResponse<>(found.getContent().stream().map(auditLogMapper::toResponse).toList(),
                pageNumber, pageSize, found.getTotalElements());
    }

    @Override
    public PageResponse<AuditLogResponse> searchOwn(String userId, AuditAction action, String from, String to, int page,
                                                    Integer size) {
        if (!StringUtils.hasText(userId)) {
            throw AppException.unauthorized("error.unauthorized");
        }
        // Cố định người thực hiện = chính người gọi; không nhận q / result để không lộ nhật ký của người khác.
        return search(action, null, userId.trim(), null, from, to, page, size);
    }

    private static Instant parseBound(String value, boolean endOfDay) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return TimeUtils.parseBound(value, endOfDay, TimeZones.VIETNAM);
        } catch (DateTimeParseException e) {
            throw AppException.badRequest("admin.date.invalid", value.trim());
        }
    }

    private static String truncate(String value, int maxLength) {
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }
}
