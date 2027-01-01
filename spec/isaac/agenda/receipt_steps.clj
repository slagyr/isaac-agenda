(ns isaac.agenda.receipt-steps
  (:require
    [gherclj.core :refer [defthen defwhen helper!]]
    [isaac.agenda.guidance-helpers]
    [isaac.agenda.receipt-helpers]))

(helper! isaac.agenda.receipt-helpers)
(helper! isaac.agenda.guidance-helpers)

(defwhen "the provider replies \"{reply:string}\" without saving" isaac.agenda.guidance-helpers/claim!)
(defwhen "the provider requests a notification and a failed capture together" isaac.agenda.guidance-helpers/parallel!)
(defwhen "the engineer attempts a capture that reads back with different text" isaac.agenda.receipt-helpers/corrupt!)
(defthen "the notification was attempted once" isaac.agenda.guidance-helpers/attempted!)
(defthen "the host has {n:int} distinct verified receipts" isaac.agenda.receipt-helpers/distinct!)
(defthen "the host has {n:int} distinct verified receipt" isaac.agenda.receipt-helpers/distinct!)
(defthen "the local receipt list for \"{crew:string}\" on turn \"{turn:string}\" matches the host" isaac.agenda.receipt-helpers/matches!)
(defthen "the local receipt list for \"{crew:string}\" on turn \"{turn:string}\" is empty" isaac.agenda.receipt-helpers/none!)
(defthen "local verification fails without printing a receipt" isaac.agenda.receipt-helpers/fails!)
