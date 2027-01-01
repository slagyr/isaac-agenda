Feature: A crew member keeps one set of standalone goals
  Background:
    Given the engineer manages crew goals without a designated login
    And the engineer sets a lifeboat goal in a conversation with no account

  @wip
  Scenario: The crew member can return to the same work from another comm
    When the engineer checks the plan while talking to a different person in Lido
    Then the engineer sees the original criteria and the instruction to wait
    When the engineer records a new review date on that plan
    Then the original conversation and a different login both see the same revision

  @wip
  Scenario: Another crew member cannot take over the engineer's plan
    When the lookout requests the engineer's plan and tries to cancel it
    Then the lookout receives no goal details and the plan stays open
