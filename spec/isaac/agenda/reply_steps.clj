(ns isaac.agenda.reply-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.reply-helpers]))

(helper! isaac.agenda.reply-helpers)

(defgiven "the engineer sent a generic inspection reminder before restart" isaac.agenda.reply-helpers/sent!)
(defwhen "the recipient asks what was planned in a fresh direct conversation" isaac.agenda.reply-helpers/question!)
(defthen "the crew can inspect exactly the reminded plan and its wait condition" isaac.agenda.reply-helpers/exact!)
(defthen "the reply has not changed the goal or sent another message" isaac.agenda.reply-helpers/unchanged!)
(defwhen "the recipient replies with just yes" isaac.agenda.reply-helpers/yes!)
(defthen "the crew is prompted to clarify without private plan details" isaac.agenda.reply-helpers/clarify!)
(defwhen "the recipient requests a later check-in and the crew revises that review" isaac.agenda.reply-helpers/defer!)
(defthen "the original wait and criteria remain with the new review date" isaac.agenda.reply-helpers/deferred!)
(defthen "the old reminder no longer resolves" isaac.agenda.reply-helpers/stale!)
(defwhen "the recipient explicitly cancels the inspection and the crew records the decision" isaac.agenda.reply-helpers/cancel!)
(defthen "only the reminded goal is cancelled" isaac.agenda.reply-helpers/cancelled!)
