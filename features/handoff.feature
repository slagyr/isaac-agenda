Feature: A crew member can finish the same work across private conversations
  A report stays with its original recipient until delivery is confirmed.

  Background:
    Given the engineer owes the captain a departure report and has started a stock check
    And the engineer has since taken on a separate beacon repair

  @wip
  Scenario: A correction reaches work that outlives the original conversation
    When the host restarts and the captain resumes in another private conversation
    And the captain removes a passenger from the departure
    Then the engineer still has only one stock check in flight
    When the original stock check returns with seven meals
    Then the saved departure report covers seven passengers with no shortage
    And only the original private destination receives the corrected report
    And the report promise is kept and the beacon repair is unchanged
    And the captain can inspect the completed departure after another restart

  @wip
  Scenario: A correspondent cannot use the captain's authority
    When another contact with the captain's display name requests and changes the departure
    Then no private details or record existence are disclosed
    And the original departure and beacon repair are unchanged

  @wip
  Scenario: Changing subjects does not redirect a delivery retry
    When the host restarts and the captain resumes in another private conversation
    And the first report delivery is confirmed unsent
    Then the departure is verified but the report is still owed
    When the host restarts and retries the outstanding delivery
    Then the original destination receives the saved report without repeating any work
