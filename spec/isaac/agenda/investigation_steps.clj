(ns isaac.agenda.investigation-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.investigation-helpers]))

(helper! isaac.agenda.investigation-helpers)

(defgiven "the engineer has a private interest in the preview service" isaac.agenda.investigation-helpers/setup!)
(defwhen "the runner reports a failed preview build without an investigation grant" isaac.agenda.investigation-helpers/denied!)
(defthen "the crew has no investigation and has spent no tokens" isaac.agenda.investigation-helpers/nothing!)
(defgiven "the operator permits local checks on preview failures" isaac.agenda.investigation-helpers/local!)
(defwhen "the runner reports the same failure twice" isaac.agenda.investigation-helpers/duplicate!)
(defwhen "the daemon restarts and checks the queue twice" isaac.agenda.investigation-helpers/checks!)
(defthen "one investigation records the storage finding and a suggested check" isaac.agenda.investigation-helpers/finding!)
(defthen "no model or repair runs" isaac.agenda.investigation-helpers/no-repair!)
(defgiven "the operator permits one bounded assessment per failure with enough tokens for one today" isaac.agenda.investigation-helpers/bounded!)
(defwhen "two preview jobs report storage failures" isaac.agenda.investigation-helpers/two!)
(defthen "the second investigation preserves the local finding and stops at the daily limit" isaac.agenda.investigation-helpers/blocked!)
(defthen "the first assessment is charged once" isaac.agenda.investigation-helpers/charged!)
(defwhen "the operator pauses the interest before the check" isaac.agenda.investigation-helpers/pause!)
(defthen "the investigation is stopped before reading the report" isaac.agenda.investigation-helpers/stopped!)
