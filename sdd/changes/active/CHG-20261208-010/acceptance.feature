Feature: Rental billing and settlement
  @BIL-BR-001
  Scenario: Immutable tariff snapshot
    Given a rental starts under an effective model tariff or default
    Then all charges use integer fen and captured rates, unaffected by later rates
  @BIL-BR-002
  Scenario: Initial and renewal billing
    Given an ACTIVATING rental then confirmed ACTIVE and renewal
    Then only confirmed activation produces rent, deposit and activation fee
    And exact renewal amount occurs once
  @BIL-BR-003
  Scenario: Overdue billing and termination cutoff
    Given an overdue rental
    Then completed UTC days are billed once through confirmed return cutoff
    And new late renewals reject
  @BIL-BR-004
  Scenario: Shared sync and durable retry
    Given simultaneous sync and a temporary dependency failure
    Then unique charges survive replay and scheduler records and retries error
  @BIL-BR-005
  Scenario: Manual fee classification
    Given approved manual fee amount and reason
    Then supported subtype creates one immutable charge and conflicting replay rejects
  @BIL-BR-006
  Scenario: Credit bounds
    Given unpaid non-deposit bill
    Then discount or waiver cannot exceed unpaid amount or reduce deposit
  @BIL-BR-007
  Scenario: Simulated payment
    Given unbilled rental and payment order
    Then sync creates fees, SUCCESS allocates once, FAILED collects nothing
    And overpayment is rejected
  @BIL-BR-008
  Scenario: Statement reconciliation and concurrency
    Given concurrent receipts
    Then paid plus credit plus outstanding equals gross charges, no overcollection
    And deposit liability is tracked separately
  @BIL-BR-009
  Scenario: Settlement
    Given terminated fully paid rental
    Then deposit refund and account closure occur once, unpaid or active account rejects
  @BIL-BR-010
  Scenario: Snapshot contract and scan
    Given renewals, return and unavailable source
    Then revision and confirmed date are consistent, failures are retried
