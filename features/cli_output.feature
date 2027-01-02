Feature: Agenda output for people and scripts

  @wip
  Scenario: Review a finding without decoding a data structure
    Given an assessed preview failure
    When the operator reads Agenda investigations without a format flag
    Then the report shows the run, finding, next action and token usage in plain text

  @wip
  Scenario: Scripts can still inspect a saved goal
    Given an operator saved a goal with EDN input and JSON output
    When the operator requests Agenda goals as EDN and JSON
    Then both formats identify the same saved goal and revision

  @wip
  Scenario: A conflicting output request cannot create a goal
    When the operator tries to save an Agenda goal with both output flags
    Then the command fails before saving anything and the goals view explains it is empty
