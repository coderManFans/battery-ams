package me.coderman.batteryams.asset.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConsumedEventServiceTest {
  private JdbcTemplate jdbc;
  private ConsumedEventService service;
  private ObjectMapper mapper;

  @BeforeEach
  void setUp() {
    jdbc = mock(JdbcTemplate.class);
    mapper = new ObjectMapper();
    when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
    service = new ConsumedEventService(jdbc);
  }

  @Test
  void inboundEventUpdatesAssetWarehouseAndActivatesRegisteredAsset() throws Exception {
    var event = mapper.readTree("""
      {"eventId":"evt-1","tenantId":1,"eventType":"warehouse.inbound.completed",
       "aggregateType":"INBOUND_ORDER","aggregateId":"IN-1",
       "data":{"warehouseId":12,"batteryCodes":["BAT-1"]}}
      """);

    service.record(event, event.toString());

    verify(jdbc).update(contains("INSERT INTO consumed_event"), eq("evt-1"), eq(1L),
      eq("warehouse.inbound.completed"), eq("INBOUND_ORDER"), eq("IN-1"), anyString());
    verify(jdbc).update(contains("UPDATE battery_asset"), eq(12L), eq(1L), eq("BAT-1"));
  }

  @Test
  void transferEventUpdatesAssetWarehouseLocation() throws Exception {
    var event = mapper.readTree("""
      {"eventId":"evt-2","tenantId":1,"eventType":"warehouse.transfer.completed",
       "aggregateType":"TRANSFER_ORDER","aggregateId":"TR-1",
       "data":{"fromWarehouseId":10,"toWarehouseId":12,"batteryCodes":["BAT-2"]}}
      """);

    service.record(event, event.toString());

    verify(jdbc).update(contains("UPDATE battery_asset"), eq(12L), eq(1L), eq("BAT-2"));
  }

  @Test
  void duplicateInboxDoesNotApplyProjection() throws Exception {
    var event = mapper.readTree("""
      {"eventId":"evt-duplicate","tenantId":1,"eventType":"warehouse.inbound.completed",
       "aggregateType":"INBOUND_ORDER","aggregateId":"IN-1","data":{"warehouseId":12,"batteryCodes":["BAT-1"]}}
      """);
    when(jdbc.update(contains("INSERT INTO consumed_event"), any(), any(), any(), any(), any(), any()))
      .thenThrow(new org.springframework.dao.DuplicateKeyException("duplicate inbox"));
    service.record(event, event.toString());
    verify(jdbc, never()).update(contains("UPDATE battery_asset"), any(), any(), any());
  }

  @Test
  void unsupportedEventFailsSoRocketMqCanRetryOrRouteToDlq() throws Exception {
    var event = mapper.readTree("""
      {"eventId":"evt-3","tenantId":1,"eventType":"warehouse.unknown",
       "aggregateType":"UNKNOWN","aggregateId":"X","data":{}}
      """);

    org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
      () -> service.record(event, event.toString()));
  }

  private com.fasterxml.jackson.databind.JsonNode outbound(long revision) throws Exception {
    return mapper.readTree("""
      {"eventId":"out-1","tenantId":1,"eventType":"warehouse.outbound.completed",
       "aggregateType":"OUTBOUND_ORDER","aggregateId":"OUT-1",
       "data":{"warehouseId":12,"batteryCodes":["BAT-1"],"movementRevisions":{"BAT-1":%d}}}
      """.formatted(revision));
  }

  private void mockPosition(long revision,long warehouse) {
    when(jdbc.queryForList(contains("FOR UPDATE"),eq(1L),eq("BAT-1")))
      .thenReturn(java.util.List.of(java.util.Map.of("revision",revision,"locationType","WAREHOUSE","locationId",warehouse)));
  }

  @Test
  void outboundClearsLocationWithoutLifecycleMutation() throws Exception {
    mockPosition(4,12);
    var event=outbound(5);
    service.record(event,event.toString());
    verify(jdbc).update(argThat(sql -> sql.contains("current_location_type=NULL") && sql.contains("current_location_id=NULL") && !sql.contains("lifecycle_status")),eq(5L),eq(1L),eq("BAT-1"),eq(4L));
  }

  @Test
  void staleOutboundDoesNotClearNewerLocation() throws Exception {
    mockPosition(6,12);
    var event=outbound(5);
    service.record(event,event.toString());
    verify(jdbc,never()).update(contains("UPDATE battery_asset"),any(Object[].class));
  }

  @Test
  void revisionGapAndEqualRevisionFail() throws Exception {
    mockPosition(4,12);
    for(long revision:new long[]{4,6}) {
      var event=outbound(revision);
      org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,()->service.record(event,event.toString()));
    }
    verify(jdbc,never()).update(contains("UPDATE battery_asset"),any(Object[].class));
  }

  @Test
  void wrongWarehouseDoesNotClearLocation() throws Exception {
    mockPosition(4,99);
    var event=outbound(5);
    org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,()->service.record(event,event.toString()));
    verify(jdbc,never()).update(contains("UPDATE battery_asset"),any(Object[].class));
  }

  @Test
  void versionedInboundAndTransferAdvanceRevision() throws Exception {
    mockPosition(4,12);
    var inbound=mapper.readTree("""
      {"eventId":"in-5","tenantId":1,"eventType":"warehouse.inbound.completed","aggregateType":"INBOUND_ORDER","aggregateId":"IN-5","data":{"warehouseId":12,"batteryCodes":["BAT-1"],"movementRevisions":{"BAT-1":5}}}
      """);
    service.record(inbound,inbound.toString());
    verify(jdbc).update(contains("warehouse_movement_revision=?"),eq(12L),eq(5L),eq(1L),eq("BAT-1"),eq(4L));
    var transfer=mapper.readTree("""
      {"eventId":"tr-5","tenantId":1,"eventType":"warehouse.transfer.completed","aggregateType":"TRANSFER_ORDER","aggregateId":"TR-5","data":{"fromWarehouseId":12,"toWarehouseId":13,"batteryCodes":["BAT-1"],"movementRevisions":{"BAT-1":5}}}
      """);
    service.record(transfer,transfer.toString());
    verify(jdbc).update(contains("warehouse_movement_revision=?"),eq(13L),eq(5L),eq(1L),eq("BAT-1"),eq(4L));
  }
}
