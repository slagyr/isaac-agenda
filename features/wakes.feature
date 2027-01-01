Feature: Durable delivery and review

  @wip
  Scenario: The comm loses a response
    Given a verified repair awaits a report on a registered alert
    When the alert repeats and the sender loses its response
    Then restart surfaces uncertainty without repeating the repair or send
    And reconciliation closes only the report
