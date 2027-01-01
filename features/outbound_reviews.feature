Feature: The crew can initiate a review without a new conversation
  Background:
    Given the engineer has a waiting inspection and a configured private review destination

  @wip
  Scenario: The clock alone brings up a review
    When the shared scheduler reaches the inspection review time
    Then the configured comm receives one check-in without private plan details
    And the plan is unchanged and conversation will not repeat the review

  @wip
  Scenario: A lost receipt after dispatch
    When the review comm loses its response and the service restarts
    Then the operator sees an uncertain delivery and no second send

  @wip
  Scenario: The destination is no longer allowed
    When the comm disallows the recipient before the inspection review
    Then the comm receives no message and the review remains available
