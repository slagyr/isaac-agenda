(ns isaac.agenda.awareness-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.agenda.awareness-helpers]))

(helper! isaac.agenda.awareness-helpers)

(defgiven "the engineer is waiting for permission to review the lifeboat inventory" isaac.agenda.awareness-helpers/waiting!)
(defwhen "the next conversation opens with a question about lifeboats" isaac.agenda.awareness-helpers/relevant!)
(defthen "the provider sees the relevant goal and its wait condition on that question" isaac.agenda.awareness-helpers/included!)
(defthen "the goal, saved conversation and cached system text are unchanged" isaac.agenda.awareness-helpers/unchanged!)
(defwhen "the next conversation opens with a question about stargazing" isaac.agenda.awareness-helpers/unrelated!)
(defthen "no plan or reminder appears in the provider request" isaac.agenda.awareness-helpers/absent!)
(defwhen "the engineer is asked about lifeboats without the management tool" isaac.agenda.awareness-helpers/denied!)
