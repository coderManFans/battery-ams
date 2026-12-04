Feature: Outbound asset synchronization
  @AST-BR-003 @AST-BR-004 @WH-BR-003 @EV-BR-003
  Scenario: Direct dispatch clears matching warehouse without changing lifecycle
    Given an AVAILABLE asset assigned to the source warehouse
    When its valid outbound event is applied
    Then both warehouse location fields are null and lifecycle remains AVAILABLE
  @WH-BR-007
  Scenario: Reserved dispatch has the same projection semantics
    Given a valid reserved dispatch
    When its outbound event is applied
    Then the matching asset warehouse association is cleared
  @EV-BR-001 @EV-BR-002
  Scenario: Duplicate event does not mutate asset twice
    Given an outbound event already committed
    When the same event ID is delivered again
    Then no second asset mutation occurs
  @AST-BR-005
  Scenario: Delayed outbound after re-inbound
    Given an asset has been re-inbound after dispatch
    When the older outbound event arrives
    Then the newer warehouse association must not be cleared

  @EV-BR-002
  Scenario: Projection failure is not acknowledged as duplicate
    Given inbox insertion succeeded in the current transaction
    When projection throws a duplicate key error
    Then the transaction rolls back and the message is retried
  @EV-BR-002
  Scenario: Concurrent redelivery after Redis lock expiration
    Given two deliveries share an event ID
    When the first commits its inbox and projection
    Then only one projection commits
  @EV-BR-003
  Scenario: Older movement revision cannot clear newer location
    Given the asset has applied a newer warehouse movement revision
    When an older outbound event arrives with a different event ID
    Then the location and lifecycle remain unchanged
