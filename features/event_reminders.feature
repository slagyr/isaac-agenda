Feature: One-time event reminders
  Background:
    Given the captain has a direct route with the Marigold launch event enabled

  @wip
  Scenario: Waiting for a deployment
    When the captain asks for a message when the launch job finishes
    Then a clock tick alone sends no event reminder
    When the operator signals launch completion twice
    And the engineer restarts and checks pending events twice
    Then the captain receives the launch reminder just once

  @wip
  Scenario: Cancelling before the signal
    When the captain asks for a message when the launch job finishes
    And the captain withdraws the event reminder in a new conversation
    And the operator signals launch completion twice
    And the engineer restarts and checks pending events twice
    Then the launch reminder stays withdrawn without sending

  @wip
  Scenario: An unobservable event
    When the captain asks to hear about an unregistered job
    Then the engineer cannot confirm a subscription or send a message

  @wip
  Scenario: Completion requires verification
    When the captain asks to hear when the key inspection goal is verified
    And the engineer records evidence for the inspection
    Then a clock tick alone sends no event reminder
    When the engineer verifies the key inspection
    And the engineer restarts and checks pending events twice
    Then the captain receives the inspection reminder just once
