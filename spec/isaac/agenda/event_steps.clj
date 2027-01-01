(ns isaac.agenda.event-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.event-helpers]))

(helper! isaac.agenda.event-helpers)

(defgiven "the captain has a direct route with the Marigold launch event enabled" isaac.agenda.event-helpers/ready!)
(defwhen "the captain asks for a message when the launch job finishes" isaac.agenda.event-helpers/job!)
(defthen "a clock tick alone sends no event reminder" isaac.agenda.event-helpers/quiet!)
(defwhen "the operator signals launch completion twice" isaac.agenda.event-helpers/finish!)
(defwhen "the engineer restarts and checks pending events twice" isaac.agenda.event-helpers/check!)
(defthen "the captain receives the launch reminder just once" isaac.agenda.event-helpers/launched!)
(defwhen "the captain withdraws the event reminder in a new conversation" isaac.agenda.event-helpers/cancel!)
(defthen "the launch reminder stays withdrawn without sending" isaac.agenda.event-helpers/withdrawn!)
(defwhen "the captain asks to hear about an unregistered job" isaac.agenda.event-helpers/unknown!)
(defthen "the engineer cannot confirm a subscription or send a message" isaac.agenda.event-helpers/declined!)
(defwhen "the captain asks to hear when the key inspection goal is verified" isaac.agenda.event-helpers/goal!)
(defwhen "the engineer records evidence for the inspection" isaac.agenda.event-helpers/evidence!)
(defwhen "the engineer verifies the key inspection" isaac.agenda.event-helpers/verify!)
(defthen "the captain receives the inspection reminder just once" isaac.agenda.event-helpers/inspected!)
