Feature: Preservation freeze coordination
  @PRS-BR-009
  Scenario: Freeze linked risk with durable participant acknowledgements
    Given an eligible tenant battery and risk
    Then the corresponding proposed rule must hold
  @PRS-BR-010
  Scenario: Multiple independent holds and correct restore
    Given an eligible tenant battery and risk
    Then the corresponding proposed rule must hold
  @PRS-BR-011
  Scenario: Warehouse movement isolation
    Given an eligible tenant battery and risk
    Then the corresponding proposed rule must hold
  @PRS-BR-012
  Scenario: Resolve with idempotent last-release semantics
    Given an eligible tenant battery and risk
    Then the corresponding proposed rule must hold
  @PRS-BR-013
  Scenario: Rental ownership remains intact
    Given an eligible tenant battery and risk
    Then the corresponding proposed rule must hold
  @PRS-BR-014
  Scenario: Resume pending operation after dependency failure
    Given an eligible tenant battery and risk
    Then the corresponding proposed rule must hold
