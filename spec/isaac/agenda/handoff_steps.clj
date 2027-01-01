(ns isaac.agenda.handoff-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.handoff-helpers]))

(helper! isaac.agenda.handoff-helpers)

(defgiven "the engineer owes the captain a departure report and has started a stock check" isaac.agenda.handoff-helpers/begin!)
(defgiven "the engineer has since taken on a separate beacon repair" isaac.agenda.handoff-helpers/repair!)
(defwhen "the host restarts and the captain resumes in another private conversation" isaac.agenda.handoff-helpers/revisit!)
(defwhen "the captain removes a passenger from the departure" isaac.agenda.handoff-helpers/correct!)
(defthen "the engineer still has only one stock check in flight" isaac.agenda.handoff-helpers/pending!)
(defwhen "the original stock check returns with seven meals" isaac.agenda.handoff-helpers/stock!)
(defthen "the saved departure report covers seven passengers with no shortage" isaac.agenda.handoff-helpers/saved!)
(defthen "only the original private destination receives the corrected report" isaac.agenda.handoff-helpers/sent!)
(defthen "the report promise is kept and the beacon repair is unchanged" isaac.agenda.handoff-helpers/kept!)
(defthen "the captain can inspect the completed departure after another restart" isaac.agenda.handoff-helpers/inspect!)
(defwhen "another contact with the captain's display name requests and changes the departure" isaac.agenda.handoff-helpers/impersonate!)
(defthen "no private details or record existence are disclosed" isaac.agenda.handoff-helpers/withheld!)
(defthen "the original departure and beacon repair are unchanged" isaac.agenda.handoff-helpers/unchanged!)

(defwhen "the first report delivery is confirmed unsent" isaac.agenda.handoff-helpers/unsent!)
(defthen "the departure is verified but the report is still owed" isaac.agenda.handoff-helpers/owed!)
(defwhen "the host restarts and retries the outstanding delivery" isaac.agenda.handoff-helpers/retry!)
(defthen "the original destination receives the saved report without repeating any work" isaac.agenda.handoff-helpers/delivered!)
