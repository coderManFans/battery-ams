package me.coderman.batteryams.workorder.dto;

import java.sql.Timestamp;

/** Existing list response projection; nullable database columns remain nullable. */
public record WorkOrderSummary(
        Long id, String workOrderNo, String workOrderType, Long batteryId, String batteryCode,
        String title, String description, String priority, String status, Long assigneeId,
        Long reporterId, Timestamp dueAt, Long version, Long linkedRiskId, Long holdRiskId,
        Long currentResultId, String lastError, Timestamp createdAt, Timestamp updatedAt) {
}
