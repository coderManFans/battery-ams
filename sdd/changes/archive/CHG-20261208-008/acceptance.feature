Feature: Telemetry risk linkage
  @TEL-BR-009
  Scenario: Late readings are retained but not alarm eligible
    Given a newer reading already accepted
    When an older or equal timestamp arrives
    Then history retains it and latest agrees across queries
    And no new alarm opens
  @TEL-BR-010
  Scenario: One unresolved alarm per battery and type
    Given repeated or concurrent threshold violations
    Then only one unresolved episode exists
    And a later violation after manual resolution opens a new episode
  @TEL-BR-011
  Scenario: Risk link intent survives ingestion
    Given HIGH, CRITICAL and MEDIUM violations
    Then HIGH and CRITICAL are pending and MEDIUM remains local
    And retries reuse alarm identity
  @TEL-BR-012
  Scenario: Critical freezes and high creates open risk
    Given a linked eligible asset
    Then HIGH risk is OPEN and CRITICAL invokes managed freeze
    And link is pending until confirmed
  @TEL-BR-013
  Scenario: Alarm resolution never releases risk
    Given a frozen critical risk
    When readings normalize and alarm is acknowledged and resolved
    Then asset stays frozen until explicit last risk release
  @TEL-BR-014
  Scenario: Dependency failure and tenant isolation
    Given missing asset or unavailable preservation
    Then link stays pending and retries when available
    And another tenant cannot query the alarm
