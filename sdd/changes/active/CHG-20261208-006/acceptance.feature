Feature: Rental lifecycle
  @RNT-BR-001
  Scenario: Create eligible rental with idempotency and exclusive ownership
    Given a dispatched AVAILABLE unassigned asset
    When create is requested twice with the same request ID
    Then the same order is returned and a different order for that battery conflicts
  @RNT-BR-002
  Scenario: Participant activation fails temporarily
    Given a durable ACTIVATING order
    When the asset command fails
    Then pending state and error persist and retry resumes the same order
  @RNT-BR-003
  Scenario: Renewal adds days to contractual end date once
    Given an ACTIVE rental
    When renewal request is replayed
    Then only one extension is committed and changed parameters conflict
  @RNT-BR-004
  Scenario: Termination waits for actual return projection
    Given an ACTIVE rental
    When termination releases the asset and returns inventory to the destination
    Then order remains RETURNING until the asset projection receipt exists
    And later rental may reuse the battery after a new dispatch
  @RNT-BR-005
  Scenario: Reject bypass of rental ownership
    Given an ACTIVE rental
    When ordinary warehouse return or manual asset transition is attempted
    Then the operation is rejected
  @RNT-BR-006
  Scenario: Query and resume pending rental
    Given a pending order
    When the service retries or tenant queries
    Then the durable order is resumed without duplicate effects and other tenants cannot access it
