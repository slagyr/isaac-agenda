Feature: Verify saved promises on the host
  A model can claim anything in a message. Only a confirmed save has a receipt.

  Background:
    Given the engineer is serving contact "cordelia" on the bridge

  @wip
  Scenario: Two promises and a retry have two distinct receipts
    When the engineer records "Call the chandlery" for "at four"
    And the engineer repeats that capture
    And the engineer records "Count the stores" for "before departure"
    Then the host has 2 distinct verified receipts
    And the local receipt list for "engineer" on turn "tide" matches the host
    And the local receipt list for "engineer" on turn "another" is empty
    And the local receipt list for "lookout" on turn "tide" is empty

  @wip
  Scenario: A model claims success without calling the tool
    When the provider replies "Tracking: Call the chandlery at four" without saving
    Then the provider received 1 request
    And the local receipt list for "engineer" on turn "tide" is empty

  @wip
  Scenario: A notification attempted alongside a failed save proves nothing
    When the provider requests a notification and a failed capture together
    Then the notification was attempted once
    And the provider received 2 requests
    And the local receipt list for "engineer" on turn "tide" is empty

  @wip
  Scenario: The published file does not match the requested promise
    When the engineer attempts a capture that reads back with different text
    Then capture is refused
    And the host has 0 distinct verified receipts
    And local verification fails without printing a receipt

  @wip
  Scenario: The provider gets a tool result without host metadata
    When the provider requests a reminder capture during a turn
    Then the tool follow-up contains the stored promise ID
    And the provider received 2 requests
    And the host has 1 distinct verified receipt
    And the local receipt list for "engineer" on turn "tide" matches the host
