Feature: Preservation freeze coordination
  @PRS-BR-009
  Scenario: Freeze linked risk with durable acknowledgement
    Given a risk linked to an eligible same-tenant battery
    When freeze is requested
    Then only one freeze record exists and risk is FROZEN after participant acknowledgement
    And mismatched asset identity is rejected
  @PRS-BR-010
  Scenario: Independent risk holds restore original lifecycle only after final release
    Given two risks against one asset
    When one is resolved
    Then the asset remains FROZEN
    And the last release restores the original lifecycle without duplicate history
  @PRS-BR-011
  Scenario: Warehouse gate protects held inventory
    Given a held battery
    When new movement, reservation, reserved dispatch, ordinary return or rental claim is attempted
    Then it is rejected
    And reservation release may proceed
    And an already committed return event can project without thawing the asset
  @PRS-BR-012
  Scenario: Resolve open or frozen risk and reject lifecycle bypass
    Given an open or confirmed frozen risk
    When resolve is requested twice
    Then it resolves once after any required acknowledgements
    And manual lifecycle bypass of managed freeze is rejected
  @PRS-BR-013
  Scenario: Rental is preserved during freeze and termination resumes after release
    Given an ACTIVE rental
    When risk freezes its asset
    Then rental reference remains and contractual renewal is allowed
    And termination stays RETURNING until freeze release and actual warehouse projection
  @PRS-BR-014
  Scenario: Partial failures resume from durable state
    Given a freeze or resolve participant temporarily fails
    When pending workflow retries
    Then the same commands resume and no false completion is recorded
