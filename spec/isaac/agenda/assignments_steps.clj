(ns isaac.agenda.assignments-steps
  (:require [gherclj.core :as g :refer [defgiven defwhen defthen helper!]]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.agenda.assignments :as a]
            [isaac.agenda.assignment-fixture :as f]
            [isaac.agenda.commitments :as c]
            [speclj.core :refer [should= should-throw]]))

(helper! isaac.agenda.assignments-steps)

(defn job [] (g/get :job))

(defn step0 []
  (g/assoc! :filesystem (fs/mem-fs))
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (let [{:keys [host assignment] :as context} (f/start!)
          id (a/share! "mate" assignment host)]
      (g/assoc! :job (assoc context :id id))
      (should= "Inspect lens" (:task (a/view! "mate" id "lookout" host))))))

(defgiven "the engineer shares a narrow beacon check with the lookout" isaac.agenda.assignments-steps/step0)

(defn step1 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (let [{:keys [host id request]} (job)]
      (a/work! "mate" id "lookout" request host
               (fn [_] (a/revoke! "mate" id) {:tokens 410 :finding "Late"})))))

(defwhen "the engineer revokes the assignment during the check" isaac.agenda.assignments-steps/step1)

(defn step2 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (let [{:keys [host id request]} (job)]
      (should-throw Exception (a/view! "mate" id "lookout" host))
      (should-throw Exception (a/complete! "mate" id "lookout" "Late" host))
      (should-throw Exception (a/work! "mate" id "lookout" request host identity))
      (should= :revoked (a/status "mate" id host)))))

(defthen "the lookout cannot retrieve or complete the assignment" isaac.agenda.assignments-steps/step2)

(defn step3 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (let [entry (c/find! "mate" (:report (job)))]
      (should= ["mate" "cordelia" :open] [(:owner entry) (get-in entry [:recipient :id]) (:state entry)]))))

(defthen "the original engineer still owes the report" isaac.agenda.assignments-steps/step3)
