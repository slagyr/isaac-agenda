Feature: A review date can bring waiting work back to mind
  Background:
    Given the engineer awaits permission to inspect the sails at noon

  @wip
  Scenario: A passing date is a reason to check in
    When the captain asks about weather before noon and again at noon
    Then only the second request mentions the due inspection and the need to wait
    And the inspection plan and its history are unchanged

  @wip
  Scenario: The same review survives a restart without nagging
    When the inspection review is offered and the crew restarts
    Then the next greeting carries no repeat reminder
    And the operator can still see the outstanding review

  @wip
  Scenario: Ineligible conversations leave the reminder available
    When a group chat and a turn without management tools arrive after noon
    Then neither request includes the inspection
    And the next eligible greeting includes the review
