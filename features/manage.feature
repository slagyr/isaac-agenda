Feature: Manage a standalone goal across Lido conversations
  Background:
    Given the captain asked the engineer to review the lifeboats only when told to start
    And the engineer meets the captain in another Lido session

  @wip
  Scenario: Asking for status does not start a review
    When the captain asks what goals are active
    Then the engineer sees the same lifeboat plan and both checks
    And the review still awaits permission with no new events

  @wip
  Scenario: A changed plan needs fresh evidence before it closes
    When the captain changes a check after the first finding
    Then the old finding cannot finish the review
    When the engineer records both current findings and verifies the review
    Then the review leaves the active list and remains available in closed goals

  @wip
  Scenario: Cancellation targets one paused goal
    When the captain pauses, resumes and then cancels the review
    Then the review is cancelled and the separate radio inspection is unchanged

  @wip
  Scenario: Another Lido principal cannot manage the captain's work
    When another login tries to discover or cancel the review
    Then the tool discloses nothing and the review remains untouched
