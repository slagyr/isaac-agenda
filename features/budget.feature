Feature: Shared limits on initiative

  @wip
  Scenario: Only one worker can afford a call
    Given two workers share the last two thousand tokens
    When the workers concurrently reserve the remaining tokens
    Then only one reservation succeeds
    And after restart a discovered cleanup cannot get a new allowance
