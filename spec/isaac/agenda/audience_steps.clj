(ns isaac.agenda.audience-steps
  (:require
    [gherclj.core :refer [defgiven defthen defwhen helper!]]
    [isaac.agenda.audience-helpers]))

(helper! isaac.agenda.audience-helpers)

(defgiven "the engineer has saved separate private promises for two contacts" isaac.agenda.audience-helpers/seed!)
(defwhen "the host selects context for the returning contact" isaac.agenda.audience-helpers/returning!)
(defwhen "the host selects context for \"{kind:string}\"" isaac.agenda.audience-helpers/audience!)
(defthen "only that contact's own promise is selected" isaac.agenda.audience-helpers/own!)
(defthen "the selected context is empty and reveals no promise in the provider request" isaac.agenda.audience-helpers/empty-view!)
