Feature: Private helper assignments

  @wip
  Scenario: Revocation during a handoff
    Given the engineer shares a narrow beacon check with the lookout
    When the engineer revokes the assignment during the check
    Then the lookout cannot retrieve or complete the assignment
    And the original engineer still owes the report
