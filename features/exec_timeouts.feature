Feature: Private, read-only investigation of host execution timeouts
  Background:
    Given a recent execution timeout among unrelated private log entries

  @wip
  Scenario: The operator enables only the execution timeout source
    When the engineer checks the log with a read-only timeout grant
    Then the assessment shows the timeout length and a safe next check
    And no command details, outgoing message or model usage are recorded

  @wip
  Scenario: A burst of timeouts
    When the engineer checks the log with a read-only timeout grant
    And another execution times out after the daemon restarts
    Then there is only one assessment during the rolling day

  @wip
  Scenario: An inactive interest
    When the engineer checks with the timeout interest paused
    Then the daemon has not opened the log or created an investigation
