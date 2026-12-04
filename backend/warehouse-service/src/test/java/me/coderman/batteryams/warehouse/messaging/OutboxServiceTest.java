package me.coderman.batteryams.warehouse.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.Map;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OutboxServiceTest {
  @Test
  void movementEventsCarryPerBatteryRevisions() throws Exception {
    var jdbc=mock(JdbcTemplate.class);
    var mapper=new ObjectMapper();
    var service=new OutboxService(jdbc,mapper);
    when(jdbc.queryForObject(anyString(),eq(Long.class),eq(1L),eq("BAT-A"))).thenReturn(3L);
    when(jdbc.queryForObject(anyString(),eq(Long.class),eq(1L),eq("BAT-B"))).thenReturn(7L);
    TransactionSynchronizationManager.setActualTransactionActive(true);
    try {
      for(String type:List.of("warehouse.inbound.completed","warehouse.transfer.completed","warehouse.outbound.completed")) {
        service.append(1,"ORDER","O-1",type,"topic","tag",Map.of("batteryCodes",List.of("BAT-B","BAT-A")));
      }
    } finally {
      TransactionSynchronizationManager.setActualTransactionActive(false);
    }
    verify(jdbc,times(3)).update(contains("INSERT INTO warehouse_movement_revision"),eq(1L),eq("BAT-A"));
    verify(jdbc,times(3)).update(contains("INSERT INTO warehouse_movement_revision"),eq(1L),eq("BAT-B"));
    var payload=ArgumentCaptor.forClass(String.class);
    verify(jdbc,times(3)).update(contains("INSERT INTO outbox_event"),anyString(),eq(1L),eq("ORDER"),eq("O-1"),anyString(),eq("topic"),eq("tag"),payload.capture());
    for(String raw:payload.getAllValues()) {
      var event=mapper.readTree(raw);
      assertEquals(3,event.path("data").path("movementRevisions").path("BAT-A").asLong());
      assertEquals(7,event.path("data").path("movementRevisions").path("BAT-B").asLong());
      assertEquals(1,event.path("eventVersion").asInt());
    }
  }

  @Test
  void movementWithoutTransactionIsRejected() {
    var jdbc=mock(JdbcTemplate.class);
    var service=new OutboxService(jdbc,new ObjectMapper());
    assertThrows(IllegalStateException.class,()->service.append(1,"ORDER","O-1","warehouse.outbound.completed","topic","tag",Map.of("batteryCodes",List.of("BAT-A"))));
    verifyNoInteractions(jdbc);
  }

  @Test
  void reservationDoesNotAllocateMovementRevision() {
    var jdbc=mock(JdbcTemplate.class);
    var service=new OutboxService(jdbc,new ObjectMapper());
    service.append(1,"ORDER","O-1","warehouse.inventory.reserved","topic","tag",Map.of("batteryCodes",List.of("BAT-A")));
    verify(jdbc,never()).update(contains("INSERT INTO warehouse_movement_revision"),any(),any());
    verify(jdbc).update(contains("INSERT INTO outbox_event"),anyString(),eq(1L),eq("ORDER"),eq("O-1"),eq("warehouse.inventory.reserved"),eq("topic"),eq("tag"),anyString());
  }
}
