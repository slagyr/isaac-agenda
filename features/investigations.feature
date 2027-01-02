Feature: Investigate a reported job failure under a crew grant
  Background:
    Given the engineer has a private interest in the preview service

  @wip
  Scenario: No initiative by default
    When the runner reports a failed preview build without an investigation grant
    Then the crew has no investigation and has spent no tokens

  @wip
  Scenario: Repeated alerts and restart
    Given the operator permits local checks on preview failures
    When the runner reports the same failure twice
    And the daemon restarts and checks the queue twice
    Then one investigation records the storage finding and a suggested check
    And no model or repair runs

  @wip
  Scenario: A daily allowance shared between runs
    Given the operator permits one bounded assessment per failure with enough tokens for one today
    When two preview jobs report storage failures
    And the daemon restarts and checks the queue twice
    Then the second investigation preserves the local finding and stops at the daily limit
    And the first assessment is charged once

  @wip
  Scenario: Revocation while waiting
    Given the operator permits local checks on preview failures
    When the runner reports the same failure twice
    And the operator pauses the interest before the check
    And the daemon restarts and checks the queue twice
    Then the investigation is stopped before reading the report
    And no model or repair runs
