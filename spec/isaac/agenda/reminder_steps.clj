(ns isaac.agenda.reminder-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.reminder-helpers]))

(helper! isaac.agenda.reminder-helpers)

(defgiven "the engineer accepts personal reminders from the captain's direct messages" isaac.agenda.reminder-helpers/ready!)
(defwhen "the captain schedules a reminder to return the keys at noon" isaac.agenda.reminder-helpers/keys!)
(defwhen "the engineer restarts before noon" isaac.agenda.reminder-helpers/before!)
(defthen "there is no reminder before noon" isaac.agenda.reminder-helpers/quiet!)
(defthen "the captain receives one reminder to return the keys at noon" isaac.agenda.reminder-helpers/noon!)
(defthen "the reminder is kept and never repeats" isaac.agenda.reminder-helpers/kept!)
(defwhen "the captain moves the reminder to one in another conversation" isaac.agenda.reminder-helpers/move!)
(defthen "the engineer skips noon and sends the reminder once at one" isaac.agenda.reminder-helpers/moved!)
(defwhen "the captain cancels that reminder" isaac.agenda.reminder-helpers/cancel!)
(defthen "the withdrawn reminder never goes out" isaac.agenda.reminder-helpers/withdrawn!)
(defwhen "the captain requests a reminder that expires at one" isaac.agenda.reminder-helpers/expires!)
(defwhen "the engineer restarts after one" isaac.agenda.reminder-helpers/after!)
(defthen "the expired reminder is closed without a message" isaac.agenda.reminder-helpers/expired!)
