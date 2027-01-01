(ns isaac.agenda.guidance-steps
  (:require
    [gherclj.core :refer [defgiven defthen defwhen helper!]]
    [isaac.agenda.guidance-helpers]))

(helper! isaac.agenda.guidance-helpers)

(defgiven "the engineer replaces capture guidance with \"{text:string}\"" isaac.agenda.guidance-helpers/replace!)
(defwhen "the provider requests a reminder capture during a turn" isaac.agenda.guidance-helpers/remind!)
(defwhen "the provider checks stores before requesting a follow-up capture" isaac.agenda.guidance-helpers/busy!)
(defwhen "the provider answers the current question without calling a tool" isaac.agenda.guidance-helpers/answer!)
(defwhen "the provider answers with the record tool denied" isaac.agenda.guidance-helpers/denied!)
(defwhen "the provider requests a reminder capture but storage fails" isaac.agenda.guidance-helpers/failure!)
(defthen "the provider sees the capture instructions and record tool" isaac.agenda.guidance-helpers/offered!)
(defthen "the provider sees neither the capture instructions nor the record tool" isaac.agenda.guidance-helpers/hidden!)
(defthen "the tool follow-up contains the stored promise ID" isaac.agenda.guidance-helpers/receipt!)
(defthen "the tool follow-up reports a capture error without a receipt" isaac.agenda.guidance-helpers/error!)
(defthen "the provider received {n:int} requests" isaac.agenda.guidance-helpers/count!)
(defthen "the provider received {n:int} request" isaac.agenda.guidance-helpers/count!)
