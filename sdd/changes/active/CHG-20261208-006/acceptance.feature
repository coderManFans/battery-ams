Feature: Rental lifecycle
  @RNT-BR-001
  Scenario: Create with replay and duplicate prevention
    Given the conditions in the proposed rental specification
    Then the corresponding rule must hold
  @RNT-BR-002
  Scenario: Activate through both participants
    Given the conditions in the proposed rental specification
    Then the corresponding rule must hold
  @RNT-BR-003
  Scenario: Renew exactly once
    Given the conditions in the proposed rental specification
    Then the corresponding rule must hold
  @RNT-BR-004
  Scenario: Terminate after projection
    Given the conditions in the proposed rental specification
    Then the corresponding rule must hold
  @RNT-BR-005
  Scenario: Prevent bypass of ownership
    Given the conditions in the proposed rental specification
    Then the corresponding rule must hold
  @RNT-BR-006
  Scenario: Query and resume pending workflow
    Given the conditions in the proposed rental specification
    Then the corresponding rule must hold
