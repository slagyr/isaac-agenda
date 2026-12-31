Feature: Keep a crew member's promises across sessions
  Recording a promise gives the operator a receipt. It does not schedule delivery.

  Background:
    Given the engineer is serving contact "cordelia" on the bridge

  @wip
  Scenario: A promise survives the end of a session
    When the engineer records "Call the chandlery" for "2030-05-14T16:00:00Z"
    Then the engineer receives a tracking receipt
    When the operator reopens the agenda for "engineer" after restart
    Then the open promises are:
      | recipient        | what               | when                 |
      | contact:cordelia | Call the chandlery | 2030-05-14T16:00:00Z |
    When the operator reopens the agenda for "lookout" after restart
    Then there are no open promises

  @wip
  Scenario: A retry and a second promise in the same turn
    When the engineer records "Check the stores" for "before departure"
    And the engineer repeats that capture
    Then both receipts identify the same promise
    When the engineer records "Report shortages" for "after the count"
    And the operator reopens the agenda for "engineer" after restart
    Then the open promises are:
      | recipient        | what             | when             |
      | contact:cordelia | Check the stores | before departure |
      | contact:cordelia | Report shortages | after the count  |

  @wip
  Scenario: A reminder must say what to do
    When the engineer records an empty action for "at four"
    Then capture is refused
    When the operator reopens the agenda for "engineer" after restart
    Then there are no open promises

  @wip
  Scenario: A missing recipient cannot be supplied by the model
    Given the turn has no identified beneficiary
    When the model claims the recipient is "cordelia" and records "Check the stores" for "at noon"
    Then capture is refused
    When the operator reopens the agenda for "engineer" after restart
    Then there are no open promises
