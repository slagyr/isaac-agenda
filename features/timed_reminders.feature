Feature: One-time personal reminders
  Background:
    Given the engineer accepts personal reminders from the captain's direct messages

  @wip
  Scenario: A scheduled reminder survives restart
    When the captain schedules a reminder to return the keys at noon
    And the engineer restarts before noon
    Then there is no reminder before noon
    And the captain receives one reminder to return the keys at noon
    And the reminder is kept and never repeats

  @wip
  Scenario: Changing the time in a new conversation
    When the captain schedules a reminder to return the keys at noon
    And the captain moves the reminder to one in another conversation
    Then the engineer skips noon and sends the reminder once at one

  @wip
  Scenario: A withdrawn reminder
    When the captain schedules a reminder to return the keys at noon
    And the captain cancels that reminder
    Then the withdrawn reminder never goes out

  @wip
  Scenario: A reminder that is no longer useful
    When the captain requests a reminder that expires at one
    And the engineer restarts after one
    Then the expired reminder is closed without a message
