(ns isaac.agenda.capture-steps
  (:require
    [gherclj.core :refer [defgiven defthen defwhen helper!]]
    [isaac.agenda.capture-helpers]))

(helper! isaac.agenda.capture-helpers)

(defgiven "the engineer is serving contact \"{id:string}\" on the bridge" isaac.agenda.capture-helpers/serving!)
(defgiven "the turn has no identified beneficiary" isaac.agenda.capture-helpers/unidentified!)
(defwhen "the engineer records \"{what:string}\" for \"{trigger:string}\"" isaac.agenda.capture-helpers/capture!)
(defwhen "the engineer records an empty action for \"{trigger:string}\"" isaac.agenda.capture-helpers/empty-action!)
(defwhen "the model claims the recipient is \"{who:string}\" and records \"{what:string}\" for \"{trigger:string}\"" isaac.agenda.capture-helpers/claimed!)
(defwhen "the engineer repeats that capture" isaac.agenda.capture-helpers/retry!)
(defwhen "the operator reopens the agenda for \"{crew:string}\" after restart" isaac.agenda.capture-helpers/reopen!)
(defthen "the engineer receives a tracking receipt" isaac.agenda.capture-helpers/received!)
(defthen "both receipts identify the same promise" isaac.agenda.capture-helpers/same!)
(defthen "the open promises are:" isaac.agenda.capture-helpers/promises!)
(defthen "there are no open promises" isaac.agenda.capture-helpers/none!)
(defthen "capture is refused" isaac.agenda.capture-helpers/refused!)
