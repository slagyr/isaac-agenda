Feature: Optional capture checks

  @wip
  Scenario: A successful write hides a second promise
    Given a reply promises two actions but saves only one
    When the authorized observer compares the reply with the saved record
    Then it reports the missing action without changing the record
    And the extra call counts against the observation limit
