(ns isaac.agenda.crew-goals-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.crew-goals-helpers]))

(helper! isaac.agenda.crew-goals-helpers)

(defgiven "the engineer manages crew goals without a designated login" isaac.agenda.crew-goals-helpers/setup!)
(defgiven "the engineer sets a lifeboat goal in a conversation with no account" isaac.agenda.crew-goals-helpers/start!)
(defwhen "the engineer checks the plan while talking to a different person in Lido" isaac.agenda.crew-goals-helpers/inspect!)
(defthen "the engineer sees the original criteria and the instruction to wait" isaac.agenda.crew-goals-helpers/waiting!)
(defwhen "the engineer records a new review date on that plan" isaac.agenda.crew-goals-helpers/reschedule!)
(defthen "the original conversation and a different login both see the same revision" isaac.agenda.crew-goals-helpers/same-plan!)
(defwhen "the lookout requests the engineer's plan and tries to cancel it" isaac.agenda.crew-goals-helpers/lookout!)
(defthen "the lookout receives no goal details and the plan stays open" isaac.agenda.crew-goals-helpers/protected!)
