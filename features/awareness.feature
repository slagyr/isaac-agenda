Feature: Recall relevant open work when its topic comes up
  Background:
    Given the engineer is waiting for permission to review the lifeboat inventory

  @wip
  Scenario: A topic can bring the plan to mind without starting it
    When the next conversation opens with a question about lifeboats
    Then the provider sees the relevant goal and its wait condition on that question
    And the goal, saved conversation and cached system text are unchanged

  @wip
  Scenario: Unrelated conversation has no goal overhead
    When the next conversation opens with a question about stargazing
    Then no plan or reminder appears in the provider request

  @wip
  Scenario: Withholding the management tool also withholds the reminder
    When the engineer is asked about lifeboats without the management tool
    Then no plan or reminder appears in the provider request
