(ns isaac.agenda.outbound-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.outbound-helpers]))

(helper! isaac.agenda.outbound-helpers)

(defgiven "the engineer has a waiting inspection and a configured private review destination" isaac.agenda.outbound-helpers/ready!)
(defwhen "the shared scheduler reaches the inspection review time" isaac.agenda.outbound-helpers/due!)
(defthen "the configured comm receives one check-in without private plan details" isaac.agenda.outbound-helpers/delivered!)
(defthen "the plan is unchanged and conversation will not repeat the review" isaac.agenda.outbound-helpers/unchanged!)
(defwhen "the review comm loses its response and the service restarts" isaac.agenda.outbound-helpers/lost!)
(defthen "the operator sees an uncertain delivery and no second send" isaac.agenda.outbound-helpers/uncertain!)
(defwhen "the comm disallows the recipient before the inspection review" isaac.agenda.outbound-helpers/blocked!)
(defthen "the comm receives no message and the review remains available" isaac.agenda.outbound-helpers/available!)

(defgiven "the engineer's only allowed iMessage handle is an email" isaac.agenda.outbound-helpers/email!)
(defwhen "a private review becomes due at that address" isaac.agenda.outbound-helpers/email-due!)
(defthen "the iMessage comm receives a single generic check-in at the exact handle" isaac.agenda.outbound-helpers/email-delivered!)
