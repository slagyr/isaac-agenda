(ns isaac.agenda.timeout-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.timeout-helpers]))

(helper! isaac.agenda.timeout-helpers)

(defgiven "a recent execution timeout among unrelated private log entries" isaac.agenda.timeout-helpers/setup!)
(defwhen "the engineer checks the log with a read-only timeout grant" isaac.agenda.timeout-helpers/check!)
(defthen "the assessment shows the timeout length and a safe next check" isaac.agenda.timeout-helpers/assessment!)
(defthen "no command details, outgoing message or model usage are recorded" isaac.agenda.timeout-helpers/private!)
(defwhen "another execution times out after the daemon restarts" isaac.agenda.timeout-helpers/again!)
(defthen "there is only one assessment during the rolling day" isaac.agenda.timeout-helpers/one!)
(defwhen "the engineer checks with the timeout interest paused" isaac.agenda.timeout-helpers/paused!)
(defthen "the daemon has not opened the log or created an investigation" isaac.agenda.timeout-helpers/none!)
