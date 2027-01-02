Feature: Follow through on a storage failure in an isolated workspace
  Background:
    Given an opted-in preview workspace with a full quota and a disposable file

  @wip
  Scenario: Wait for an operator
    When the scheduler assesses the storage failure
    Then the operator sees free space and the largest permitted directories
    And cleanup awaits approval without touching the file

  @wip
  Scenario: An approval survives restart
    When the scheduler assesses the storage failure
    And the operator approves the proposed cleanup
    And Agenda restarts and processes the approval
    Then the approved file alone is gone and the space goal is verified

  @wip
  Scenario: A refusal survives restart
    When the scheduler assesses the storage failure
    And the operator declines the proposed cleanup
    And Agenda restarts and checks for work
    Then the file remains and the cleanup is declined

  @wip
  Scenario: The file changed
    When the scheduler assesses the storage failure
    And the operator approves the proposed cleanup
    And a new file replaces the approved one
    And Agenda restarts and checks for work
    Then the replacement is preserved and the goal is not verified
