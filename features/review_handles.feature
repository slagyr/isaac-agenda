Feature: Direct iMessage review addresses

  @wip
  Scenario: The operator chose an email handle for iMessage
    Given the engineer's only allowed iMessage handle is an email
    When a private review becomes due at that address
    Then the iMessage comm receives a single generic check-in at the exact handle
