Feature: Guidance for recording promises during a turn
  The provider sees the instructions only alongside the capture tool.
  A receipt confirms storage. It cannot schedule a reminder.

  Background:
    Given the engineer is serving contact "cordelia" on the bridge

  @wip
  Scenario: Record a concrete reminder before confirming it
    When the provider requests a reminder capture during a turn
    Then the provider sees the capture instructions and record tool
    And the tool follow-up contains the stored promise ID
    And the open promises are:
      | recipient        | what               | when                 |
      | contact:cordelia | Call the chandlery | 2030-05-14T16:00:00Z |
    And the provider received 2 requests

  @wip
  Scenario: A busy turn records the promise after other work
    When the provider checks stores before requesting a follow-up capture
    Then the provider sees the capture instructions and record tool
    And the tool follow-up contains the stored promise ID
    And the open promises are:
      | recipient        | what                       | when                  |
      | contact:cordelia | Report remaining shortages | after resupply arrives |
    And the provider received 3 requests

  @wip
  Scenario: No background check for an immediate answer
    When the provider answers the current question without calling a tool
    Then the provider sees the capture instructions and record tool
    And there are no open promises
    And the provider received 1 request

  @wip
  Scenario: A denied tool cannot be advertised through a Markdown replacement
    Given the engineer replaces capture guidance with "Log every watch."
    When the provider answers with the record tool denied
    Then the provider sees neither the capture instructions nor the record tool
    And there are no open promises
    And the provider received 1 request

  @wip
  Scenario: A failed write supplies no tracking receipt
    When the provider requests a reminder capture but storage fails
    Then the provider sees the capture instructions and record tool
    And the tool follow-up reports a capture error without a receipt
    And there are no open promises
    And the provider received 2 requests
