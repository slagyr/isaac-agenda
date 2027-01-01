Feature: Commitments change independently

  @wip
  Scenario: Two promises fall due at four
    Given two different promises are due at four
    When the recipient corrects one promise and the host restarts
    Then only the agreed revision changes
    And a late reminder expires without changing the other promise
