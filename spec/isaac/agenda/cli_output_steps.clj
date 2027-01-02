(ns isaac.agenda.cli-output-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.cli-output-helpers]))

(helper! isaac.agenda.cli-output-helpers)

(defgiven "an assessed preview failure" isaac.agenda.cli-output-helpers/assessed!)
(defwhen "the operator reads Agenda investigations without a format flag" isaac.agenda.cli-output-helpers/inspect!)
(defthen "the report shows the run, finding, next action and token usage in plain text" isaac.agenda.cli-output-helpers/plain!)
(defgiven "an operator saved a goal with EDN input and JSON output" isaac.agenda.cli-output-helpers/save!)
(defwhen "the operator requests Agenda goals as EDN and JSON" isaac.agenda.cli-output-helpers/formats!)
(defthen "both formats identify the same saved goal and revision" isaac.agenda.cli-output-helpers/same!)
(defwhen "the operator tries to save an Agenda goal with both output flags" isaac.agenda.cli-output-helpers/conflict!)
(defthen "the command fails before saving anything and the goals view explains it is empty" isaac.agenda.cli-output-helpers/empty-goals!)
