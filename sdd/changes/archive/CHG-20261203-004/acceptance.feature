Feature: Current-contract outbound asset synchronization
  @AST-BR-008 @WH-BR-010
  Scenario: Direct and reserved dispatch clear source location
    Given an AVAILABLE asset is inbound and transferred to its source warehouse
    When direct or reserved dispatch completes through RocketMQ
    Then inventory is DISPATCHED and both asset location fields are null
    And lifecycle remains AVAILABLE and asset version advances
  @EV-BR-004
  Scenario: Transactional per-battery revisions
    Given a movement event with distinct battery codes
    When the warehouse appends it within a transaction
    Then each code receives a movement revision in the payload
    And movement outside a transaction fails and reservation alone allocates no revision
  @EV-BR-005
  Scenario: Current movement advances and stale movement is ignored
    Given an asset has an applied movement revision
    When the next valid inbound or transfer arrives
    Then its location and revision advance
    And older outbound does not mutate a newer location
    And equal revision for a new delivery, revision gaps and outbound source mismatch fail
  @EV-BR-006
  Scenario: Duplicate and failed batches are transactionally safe
    Given a versioned outbound event
    When it is delivered twice or concurrently with the same event ID
    Then its projection commits once
    When a batch fails after an earlier asset update
    Then inbox and earlier asset updates roll back
