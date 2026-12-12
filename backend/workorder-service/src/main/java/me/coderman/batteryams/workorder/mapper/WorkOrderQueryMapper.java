package me.coderman.batteryams.workorder.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import me.coderman.batteryams.workorder.dto.WorkOrderSummary;

@Mapper
public interface WorkOrderQueryMapper {
    long count(@Param("tenantId") long tenantId, @Param("status") String status, @Param("type") String type);

    List<WorkOrderSummary> list(@Param("tenantId") long tenantId, @Param("status") String status,
            @Param("type") String type, @Param("size") int size, @Param("offset") long offset);
}
