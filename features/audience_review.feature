Feature: Synthetic audience policy review

  @wip
  Scenario: Changing readers on one crew
    Given two private contacts and a channel use one crew
    When the synthetic reader switches from the first contact to the channel
    Then only authorized shared material reaches ranking and rendering
    And a delegate and an ordinary viewer cannot inherit operator access
