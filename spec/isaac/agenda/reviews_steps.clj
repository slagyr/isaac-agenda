(ns isaac.agenda.reviews-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.reviews-helpers]))

(helper! isaac.agenda.reviews-helpers)

(defgiven "the engineer awaits permission to inspect the sails at noon" isaac.agenda.reviews-helpers/awaiting!)
(defwhen "the captain asks about weather before noon and again at noon" isaac.agenda.reviews-helpers/weather!)
(defthen "only the second request mentions the due inspection and the need to wait" isaac.agenda.reviews-helpers/boundary!)
(defthen "the inspection plan and its history are unchanged" isaac.agenda.reviews-helpers/unchanged!)
(defwhen "the inspection review is offered and the crew restarts" isaac.agenda.reviews-helpers/restart!)
(defthen "the next greeting carries no repeat reminder" isaac.agenda.reviews-helpers/quiet!)
(defthen "the operator can still see the outstanding review" isaac.agenda.reviews-helpers/outstanding!)
(defwhen "a group chat and a turn without management tools arrive after noon" isaac.agenda.reviews-helpers/ineligible!)
(defthen "neither request includes the inspection" isaac.agenda.reviews-helpers/omitted!)
(defthen "the next eligible greeting includes the review" isaac.agenda.reviews-helpers/available!)
