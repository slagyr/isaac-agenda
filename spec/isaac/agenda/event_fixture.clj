(ns isaac.agenda.event-fixture
  (:require [isaac.agenda.cli]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agenda.outbound-fixture :as d]
            [isaac.agenda.reminder-fixture :as t]
            [isaac.foundation.cli.api :as cli]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [should=]]))

(def route (assoc d/route :jobs {"launch-42" "Launch job 42 finishes"} :goal-events true))
(def job {:op "watch" :event "job-finished" :match "launch-42" :what "Check the launch result"})
(defn install! []
  (let [disk (fs/instance)]
    (fs/spit disk "/ship/config/isaac.edn"
             (pr-str {:defaults {:frequencies {:crew :engineer}}
                      :crew {:engineer {:agenda {:crew-goals true} :tools {:allow [:agenda/reminder]}}}
                      :agenda {:reminder-delivery {:engineer route}}}))
    (let [{:keys [errors config]} (loader/load-config-result {:root "/ship" :fs disk})]
      (should= [] errors)
      (should= route (get-in config [:agenda :reminder-delivery :engineer]))
      (loader/set-snapshot! (assoc config :comms {"phone" d/slot}) "Event fixture"))))

(defn fresh [run]
  (t/fresh (fn [events] (install!) (run events))))

(defn signal! [key]
  (let [code (atom nil)]
    (binding [*err* (java.io.StringWriter.)]
      (with-out-str (reset! code (cli/run :agenda {:root "/ship" :_raw-args ["signal" "engineer" key]}))))
    @code))

(defn events [] (:events (t/call! (t/host) {:op "events"})))

(defn goal! []
  (f/create! (t/host) (assoc f/plan :outcome "Inspect keys" :done-when ["Keys counted"])))

(defn watch [id]
  {:op "watch" :event "goal-verified" :match id :revision 1 :what "Inspection verified"})

(defn evidence! [id revision]
  (goals/submit! "engineer" {:op :evidence :id id :revision revision :criterion "Keys counted"
                             :uses [] :finding "Six keys"}))
(defn verify! [id revision]
  (goals/submit! "engineer" {:op :verify :id id :revision revision}))
