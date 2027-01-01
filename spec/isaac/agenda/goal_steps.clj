(ns isaac.agenda.goal-steps
  (:require
    [gherclj.core :refer [defgiven defwhen defthen helper!]]
    [isaac.agenda.goal-helpers]))

(helper! isaac.agenda.goal-helpers)

(defwhen "the engineer opens a private repair goal without a requester" isaac.agenda.goal-helpers/repair!)
(defthen "the operator reopens the engineer's repair plan after restart" isaac.agenda.goal-helpers/reloaded!)
(defthen "the lookout has no goals" isaac.agenda.goal-helpers/isolated!)
(defgiven "the engineer has a departure goal with stock and shortage evidence" isaac.agenda.goal-helpers/ready!)
(defwhen "a later turn in another session removes a passenger" isaac.agenda.goal-helpers/correct!)
(defthen "the departure goal retains only current stock evidence and both turns in its history" isaac.agenda.goal-helpers/retained!)
(defthen "the repair goal is unchanged" isaac.agenda.goal-helpers/unchanged!)
(defthen "verification using the original departure revision is refused" isaac.agenda.goal-helpers/stale!)
(defthen "verification without a corrected shortage is refused" isaac.agenda.goal-helpers/refused!)
(defwhen "the engineer checks the corrected shortage and verifies the departure" isaac.agenda.goal-helpers/recheck!)
(defthen "the departure goal is verified" isaac.agenda.goal-helpers/verified!)
(defwhen "the operator links the last promise to the departure" isaac.agenda.goal-helpers/link!)
(defwhen "the operator verifies the departure" isaac.agenda.goal-helpers/verify-departure!)
(defthen "the verified departure has two linked promises" isaac.agenda.goal-helpers/linked!)
(defwhen "departure needs the repair" isaac.agenda.goal-helpers/prerequisite!)
(defthen "the reverse dependency is refused" isaac.agenda.goal-helpers/cycle!)
(defthen "the departure cannot be verified while the repair is open" isaac.agenda.goal-helpers/refused!)
(defwhen "the engineer verifies the repair" isaac.agenda.goal-helpers/verify-repair!)
