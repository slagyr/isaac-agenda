(ns isaac.agenda.manage-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.manage-helpers]))

(helper! isaac.agenda.manage-helpers)

(defgiven "the captain asked the engineer to review the lifeboats only when told to start" isaac.agenda.manage-helpers/begin!)
(defgiven "the engineer meets the captain in another Lido session" isaac.agenda.manage-helpers/revisit!)
(defwhen "the captain asks what goals are active" isaac.agenda.manage-helpers/ask!)
(defthen "the engineer sees the same lifeboat plan and both checks" isaac.agenda.manage-helpers/criteria!)
(defthen "the review still awaits permission with no new events" isaac.agenda.manage-helpers/untouched!)
(defwhen "the captain changes a check after the first finding" isaac.agenda.manage-helpers/revise!)
(defthen "the old finding cannot finish the review" isaac.agenda.manage-helpers/stale!)
(defwhen "the engineer records both current findings and verifies the review" isaac.agenda.manage-helpers/verify!)
(defthen "the review leaves the active list and remains available in closed goals" isaac.agenda.manage-helpers/closed!)
(defwhen "the captain pauses, resumes and then cancels the review" isaac.agenda.manage-helpers/cancel!)
(defthen "the review is cancelled and the separate radio inspection is unchanged" isaac.agenda.manage-helpers/cancelled!)
(defwhen "another login tries to discover or cancel the review" isaac.agenda.manage-helpers/intrude!)
(defthen "the tool discloses nothing and the review remains untouched" isaac.agenda.manage-helpers/denied!)
