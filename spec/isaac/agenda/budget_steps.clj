(ns isaac.agenda.budget-steps
  (:require [gherclj.core :as g :refer [defgiven defwhen defthen helper!]]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.agenda.budget :as b]
            [isaac.agenda.budget-fixture :as f]
            [isaac.agenda.journal :as j]
            [speclj.core :refer [should= should-throw]]))

(helper! isaac.agenda.budget-steps)

(defn worker [start request host]
  (future
    @start
    (try (b/execute! "mate" request host (constantly {:tokens 1900})) :ok
         (catch Exception _ :refused))))

(defn step0 []
  (g/assoc! :filesystem (fs/mem-fs))
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (g/assoc! :job (f/start!))))

(defgiven "two workers share the last two thousand tokens" isaac.agenda.budget-steps/step0)

(defn step1 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (let [{:keys [request host]} (g/get :job)
          start (promise)
          workers [(worker start request host) (worker start request host)]]
      (deliver start true)
      (g/assoc! :results (mapv deref workers)))))

(defwhen "the workers concurrently reserve the remaining tokens" isaac.agenda.budget-steps/step1)

(defn step2 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (should= {:ok 1 :refused 1} (frequencies (g/get :results)))))

(defthen "only one reservation succeeds" isaac.agenda.budget-steps/step2)

(defn step3 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (let [{:keys [goal request host interest]} (g/get :job)
          child (f/goal! "Cleanup")]
      (should= goal (b/discover! "mate" goal child))
      (should-throw Exception (b/open! "mate" child interest host))
      (should-throw Exception (b/execute! "mate" (assoc request :goal child :input 0 :cached 0) host identity))
      (should= 2000 (get-in (j/state "mate") [[:account goal] :spent])))))

(defthen "after restart a discovered cleanup cannot get a new allowance" isaac.agenda.budget-steps/step3)
