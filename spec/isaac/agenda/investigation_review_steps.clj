(ns isaac.agenda.investigation-review-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.investigation-review-helpers]))

(helper! isaac.agenda.investigation-review-helpers)

(defgiven "a private preview finding ready for review" isaac.agenda.investigation-review-helpers/ready!)
(defwhen "the operator acknowledges the finding and restarts Agenda" isaac.agenda.investigation-review-helpers/acknowledge!)
(defthen "the decision and original finding remain available" isaac.agenda.investigation-review-helpers/acknowledged!)
(defthen "a conflicting dismissal is refused" isaac.agenda.investigation-review-helpers/refused!)
(defwhen "the operator dismisses the finding twice" isaac.agenda.investigation-review-helpers/dismiss!)
(defthen "the same dismissal is returned and the finding remains available" isaac.agenda.investigation-review-helpers/dismissed!)
(defwhen "the operator promotes the finding twice with a read-only plan" isaac.agenda.investigation-review-helpers/promote!)
(defthen "one open goal depends on the verified assessment and shares its budget" isaac.agenda.investigation-review-helpers/shared!)
(defthen "no new work has run" isaac.agenda.investigation-review-helpers/idle!)
(defwhen "an enabled local conversation starts and another follows" isaac.agenda.investigation-review-helpers/conversations!)
(defthen "only the first conversation gets a generic investigation notice" isaac.agenda.investigation-review-helpers/once!)
(defthen "neither conversation gets an investigation notice" isaac.agenda.investigation-review-helpers/quiet!)
