Feature: Private goals survive changes of subject and session
  A crew member can verify work independently of delivering a promise.

  Background:
    Given the engineer is serving contact "cordelia" on the bridge

  @wip
  Scenario: A goal can stand alone
    When the engineer opens a private repair goal without a requester
    Then the operator reopens the engineer's repair plan after restart
    And the lookout has no goals
    When the operator reopens the agenda for "engineer" after restart
    Then there are no open promises

  @wip
  Scenario: A passenger correction preserves the count and the separate repair
    Given the engineer has a departure goal with stock and shortage evidence
    And the engineer opens a private repair goal without a requester
    When a later turn in another session removes a passenger
    Then the departure goal retains only current stock evidence and both turns in its history
    And the repair goal is unchanged
    And verification using the original departure revision is refused
    And verification without a corrected shortage is refused
    When the engineer checks the corrected shortage and verifies the departure
    Then the departure goal is verified

  @wip
  Scenario: Finishing work does not deliver either report
    Given the engineer has a departure goal with stock and shortage evidence
    When the engineer records "Report shortages" for "after the count"
    And the operator links the last promise to the departure
    And the engineer records "Send the handoff" for "before departure"
    And the operator links the last promise to the departure
    And the operator verifies the departure
    Then the verified departure has two linked promises
    When the operator reopens the agenda for "engineer" after restart
    Then the open promises are:
      | recipient        | what             | when             |
      | contact:cordelia | Report shortages | after the count  |
      | contact:cordelia | Send the handoff | before departure |

  @wip
  Scenario: A prerequisite blocks completion without transferring authority
    Given the engineer has a departure goal with stock and shortage evidence
    And the engineer opens a private repair goal without a requester
    When departure needs the repair
    Then the reverse dependency is refused
    And the departure cannot be verified while the repair is open
    When the engineer verifies the repair
    And the operator verifies the departure
    Then the departure goal is verified
