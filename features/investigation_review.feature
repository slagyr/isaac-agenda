Feature: Follow through on investigation findings

  Background:
    Given a private preview finding ready for review

  @wip
  Scenario: Keep a decision across restarts
    When the operator acknowledges the finding and restarts Agenda
    Then the decision and original finding remain available
    And a conflicting dismissal is refused

  @wip
  Scenario: Dismiss a finding without deleting evidence
    When the operator dismisses the finding twice
    Then the same dismissal is returned and the finding remains available

  @wip
  Scenario: Open a bounded follow-up
    When the operator promotes the finding twice with a read-only plan
    Then one open goal depends on the verified assessment and shares its budget
    And no new work has run

  @wip
  Scenario: Mention a pending review privately
    When an enabled local conversation starts and another follows
    Then only the first conversation gets a generic investigation notice

  @wip
  Scenario: No reminder after review
    When the operator dismisses the finding twice
    And an enabled local conversation starts and another follows
    Then neither conversation gets an investigation notice
