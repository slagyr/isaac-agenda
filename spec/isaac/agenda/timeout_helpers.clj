(ns isaac.agenda.timeout-helpers
  (:require [gherclj.core :as g]
            [isaac.agenda.investigation-fixture :as f]
            [isaac.agenda.journal :as j]
            [isaac.agenda.timeout-fixture :as t]
            [isaac.agent.comm.memory :as memory]
            [isaac.agent.comm.registry :as registry]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [should= should-contain should-not-contain]]))

(defn setup! []
  (g/assoc! :calls (atom []))
  (g/assoc! :sends (atom []))
  (g/assoc! :disk (fs/mem-fs))
  (nexus/-with-nexus {:root "/ship" :fs (g/get :disk)}
    (g/assoc! :interest (f/setup!))
    (t/log! (str t/private-line t/recent))))

(defn- reopen! [run]
  (binding [registry/*registry* (atom (registry/fresh-registry))]
    (nexus/-with-nexus {:root "/ship" :fs (g/get :disk)}
      (registry/register-instance! "phone" (memory/channel (g/get :sends)))
      (f/register! (g/get :calls))
      (t/install! (g/get :interest) t/grant)
      (run)
      (g/assoc! :rows (f/results))
      (g/assoc! :journal (j/state "engineer")))))

(defn check! [] (reopen! f/tick!))

(defn again! []
  (reopen! #(do (t/log! (t/line f/at 35000)) (f/tick!))))

(defn paused! []
  (let [reads (atom 0)]
    (reopen! (fn []
               (f/pause! (g/get :interest))
               (with-redefs [fs/read-bytes (fn [& _] (swap! reads inc) nil)]
                 (f/tick!))))
    (g/assoc! :reads @reads)))

(defn assessment! []
  (let [[row] (g/get :rows)]
    (should= [:review :timeout 95000] (mapv row [:state :category :timeout-ms]))
    (should-contain "95000 ms" (first (:findings row)))
    (should-contain "whether the operation took effect before retrying" (first (:findings row)))))

(defn private! []
  (should-not-contain "sensitive" (pr-str (g/get :journal)))
  (should= [] @(g/get :sends))
  (should= [] @(g/get :calls))
  (should= [0] (mapv :spent (g/get :rows))))

(defn one! [] (should= [95000] (mapv :timeout-ms (g/get :rows))))

(defn none! []
  (should= 0 (g/get :reads))
  (should= [] (g/get :rows)))
