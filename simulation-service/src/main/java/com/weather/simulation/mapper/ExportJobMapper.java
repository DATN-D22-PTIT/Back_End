package com.weather.simulation.mapper;

import com.weather.simulation.dto.response.ExportJobResponse;
import com.weather.simulation.model.ExportJob;
import org.springframework.stereotype.Component;

/** Yêu cầu xuất dữ liệu -> DTO. */
@Component
public class ExportJobMapper {

    /** @param errorMessage thông báo lỗi đã dịch (null nếu không lỗi) */
    public ExportJobResponse toResponse(ExportJob j, String errorMessage) {
        ExportJob.Filter f = j.getFilterCriteria();
        ExportJobResponse.FilterCriteria filter = f == null ? null
                : new ExportJobResponse.FilterCriteria(f.getDataset() != null ? f.getDataset() : j.getDataset(),
                f.getRegionCodes(), f.getFrom(), f.getTo(), f.getMetrics(), f.getSessionId());
        return new ExportJobResponse(j.getId(), j.getDataset(), j.getStatus(), j.getFormat(), filter, j.getRequestedBy(),
                j.getRequestedByName(), j.getFileName(), j.getFileSize(), j.getRowCount(), j.getTruncated(),
                j.getErrorCode(), errorMessage, j.getCreatedAt(), j.getStartedAt(), j.getFinishedAt(), j.getExpiresAt());
    }
}
