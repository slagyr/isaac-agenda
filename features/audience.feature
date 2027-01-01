Feature: Select private promises for a verified requester
  A host may select private context only for the authenticated contact in a direct conversation.

  Background:
    Given the engineer has saved separate private promises for two contacts

  @wip
  Scenario: The same contact returns in a different session
    When the host selects context for the returning contact
    Then only that contact's own promise is selected

  @wip
  Scenario Outline: An unverified audience has the same view as an empty agenda
    When the host selects context for "<audience>"
    Then the selected context is empty and reveals no promise in the provider request

    Examples:
      | audience                 |
      | a different contact      |
      | a matching display name  |
      | an unauthenticated party |
      | a public space           |
      | a delegated worker       |
      | a mismatched beneficiary |
      | a shared browser         |
      | a missing turn           |
      | an unknown audience      |
