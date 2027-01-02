(ns isaac.agenda.disk-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.disk-helpers]))

(helper! isaac.agenda.disk-helpers)

(defgiven "an opted-in preview workspace with a full quota and a disposable file" isaac.agenda.disk-helpers/setup!)
(defwhen "the scheduler assesses the storage failure" isaac.agenda.disk-helpers/assess!)
(defthen "the operator sees free space and the largest permitted directories" isaac.agenda.disk-helpers/usage!)
(defthen "cleanup awaits approval without touching the file" isaac.agenda.disk-helpers/waiting!)
(defwhen "the operator approves the proposed cleanup" isaac.agenda.disk-helpers/approve!)
(defwhen "Agenda restarts and processes the approval" isaac.agenda.disk-helpers/process!)
(defthen "the approved file alone is gone and the space goal is verified" isaac.agenda.disk-helpers/verified!)
(defwhen "the operator declines the proposed cleanup" isaac.agenda.disk-helpers/decline!)
(defwhen "Agenda restarts and checks for work" isaac.agenda.disk-helpers/tick!)
(defthen "the file remains and the cleanup is declined" isaac.agenda.disk-helpers/declined!)
(defwhen "a new file replaces the approved one" isaac.agenda.disk-helpers/replace!)
(defthen "the replacement is preserved and the goal is not verified" isaac.agenda.disk-helpers/unchanged!)
