(ns isaac.agenda.reminder-fixture
  (:require [clojure.edn :as edn]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agenda.outbound-fixture :as d]
            [isaac.agenda.reply-fixture :as r]
            [isaac.agenda.review-service :as service]
            [isaac.agenda.reviews :as reviews]
            [isaac.agent.comm.memory :as memory]
            [isaac.agent.comm.registry :as registry]
            [isaac.agent.tool.registry :as tools]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.foundation.reconfigurable :as life]
            [isaac.foundation.scheduler.runtime :as scheduler]
            [speclj.core :refer [should=]])
  (:import (java.time Clock ZoneOffset)))

(def noon (.plusSeconds d/at 3600))
(def one (.plusSeconds noon 3600))
(def request {:op "schedule" :what "Return the keys" :at "2030-05-14T12:00:00-05:00"})

(defn install! [route slot]
  (loader/set-snapshot! (assoc (d/snapshot) :agenda {:reminder-delivery {"engineer" route}}
                                           :comms {"phone" slot}) "Test personal reminder route"))

(defn reopen [disk events run]
  (binding [registry/*registry* (atom (registry/fresh-registry))
            reviews/*clock* (Clock/fixed d/at ZoneOffset/UTC)]
    (f/fresh disk
      (fn []
        (f/configure! {})
        (install! d/route d/slot)
        (registry/register-instance! "phone" (memory/channel events))
        (run)))))

(defn fresh [run]
  (let [events (atom [])]
    (reopen (fs/mem-fs) events #(run events))))

(defn host [] (r/reply! "Remind me to return the keys." {}))

(defn raw [context args]
  (tools/execute "agenda__reminder" args #{"agenda__reminder"} nil nil {:host-context context}))

(defn call! [context args]
  (let [result (raw context args)]
    (should= nil (:error result))
    (edn/read-string (:result result))))

(defn tick! [instant]
  (let [runtime (scheduler/create {:clock (constantly instant)})
        instance (service/make {})
        slice (:agenda (d/snapshot))]
    (nexus/register! [:scheduler] runtime)
    (try
      (life/on-load instance slice)
      (let [[task] (scheduler/list-tasks runtime)]
        (should= :interval (get-in task [:trigger :kind]))
        ((:handler task) {:now instant}))
      (finally
        (life/on-unload instance slice)
        (scheduler/shutdown! runtime)))))
