Feature: Returning to a waiting goal by direct reply
  Background:
    Given the engineer sent a generic inspection reminder before restart

  @wip
  Scenario: A question from a new conversation
    When the recipient asks what was planned in a fresh direct conversation
    Then the crew can inspect exactly the reminded plan and its wait condition
    And the reply has not changed the goal or sent another message

  @wip
  Scenario: Hesitation and ambiguous consent
    When the recipient replies with just yes
    Then the crew is prompted to clarify without private plan details
    And the reply has not changed the goal or sent another message

  @wip
  Scenario: An explicit request for another date
    When the recipient requests a later check-in and the crew revises that review
    Then the original wait and criteria remain with the new review date
    And the old reminder no longer resolves

  @wip
  Scenario: A confirmed cancellation
    When the recipient explicitly cancels the inspection and the crew records the decision
    Then only the reminded goal is cancelled
    And the old reminder no longer resolves
