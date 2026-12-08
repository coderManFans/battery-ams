Feature: Managed work orders
  @WO-BR-009
  Scenario: Same-tenant asset and risk identity and create replay
    Given an eligible linked battery and optional matching risk
    When create is repeated with the same request
    Then one order and one creation log exist
    And mismatched identity or changed payload conflicts
  @WO-BR-010
  Scenario: Assignment, start and cancellation guards
    Given a managed order
    When an unassigned operator starts or accepts
    Then it is rejected
    And cancellation after start is forbidden
  @WO-BR-011
  Scenario: Independent workorder hold must be confirmed
    Given an accepted work order
    When starting
    Then IN_PROGRESS requires a confirmed preservation hold
    And warehouse movement is blocked
  @WO-BR-012
  Scenario: Structured results and independent review
    Given an in-progress work order
    When FAIL or ATTENTION is submitted
    Then completion is rejected and reviewer may send it for rework
    And PASS requires a distinct reviewer and the current result ID
    And repeated result request is idempotent
  @WO-BR-013
  Scenario: Workorder release preserves other risk holds
    Given a PASS result and another independent risk
    When approval completes
    Then only workorder-owned risk resolves and other hold stays
    And generic risk resolution cannot release the workorder-owned hold
  @WO-BR-014
  Scenario: Pending workflow recovery and audit
    Given participant temporary failure
    Then STARTING or COMPLETING remains durable with error
    And retry completes only after receipt
    And tenant-scoped results and logs remain
