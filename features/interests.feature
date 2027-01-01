Feature: Interests confer no authority

  @wip
  Scenario: Restrictions survive a quiet month
    Given a standing restriction protects the beacon
    When a month passes and the crew broadens the subject
    Then the operator grant is still limited to the beacon
    And pausing stops initiative and requested work still respects the rule
