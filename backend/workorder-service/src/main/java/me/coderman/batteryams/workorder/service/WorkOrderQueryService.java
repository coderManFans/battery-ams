package me.coderman.batteryams.workorder.service;

import java.util.List;
import me.coderman.batteryams.workorder.dto.WorkOrderSummary;
import me.coderman.batteryams.workorder.mapper.WorkOrderQueryMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class WorkOrderQueryService {
    private final WorkOrderQueryMapper mapper;

    public WorkOrderQueryService(WorkOrderQueryMapper mapper) {
        this.mapper = mapper;
    }

    /** Preserve the existing tenant filter, optional filters and one-based paging contract. */
    public Page list(long tenantId, String status, String type, int page, int size) {
        if (tenantId <= 0 || page < 1 || size < 1 || size > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid paging");
        }
        String statusFilter = status == null || status.isBlank() ? null : status;
        String typeFilter = type == null || type.isBlank() ? null : type;
        long total = mapper.count(tenantId, statusFilter, typeFilter);
        return new Page(mapper.list(tenantId, statusFilter, typeFilter, size, (long) (page - 1) * size),
                page, size, total);
    }

    public record Page(List<WorkOrderSummary> data, int page, int size, long total) {
    }
}
