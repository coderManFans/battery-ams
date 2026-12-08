Feature: Return an already eligible dispatched battery
  @WH-BR-011
  Scenario: Return to same or different active warehouse and repeat cycle
    Given dispatched inventory and AVAILABLE unassigned asset
    When explicit return succeeds
    Then inventory is AVAILABLE with the same identity and asset is assigned
    And repeat return fails until dispatched again
  @WH-BR-011
  Scenario: Invalid return requests fail
    Given dispatched inventory
    When destination, identity or batch membership is invalid
    Then no return is committed
  @AST-BR-009 @EV-BR-007
  Scenario: Versioned return projection
    Given an AVAILABLE unassigned asset
    When the next RETURN event is consumed
    Then location is restored and lifecycle unchanged
    And duplicate delivery does not advance twice
  @AST-BR-009 @EV-BR-007
  Scenario: Incompatible or unversioned return is rejected
    Given assigned or frozen asset or missing movement revision
    When the RETURN event is applied
    Then the inbox and projection transaction rolls back
