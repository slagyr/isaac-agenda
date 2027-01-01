(ns isaac.agenda.outbound-fixture
  (:require [isaac.agenda.goals :as goals]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agenda.reviews :as reviews]
            [isaac.agent.comm.memory :as memory]
            [isaac.agent.comm.protocol :as comm]
            [isaac.agent.comm.registry :as registry]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs])
  (:import (java.time Instant Clock ZoneOffset)))

(def at (Instant/parse "2030-05-14T16:00:00Z"))
(def phone "+12025550123")
(def route {:enabled true :comm "phone" :to phone})
(def slot {:type "imessage" :crew "engineer" :comm/allow-to [phone]})
(defn snapshot [] (loader/snapshot "Test review policy"))

(defn install! [destination channel]
  (loader/set-snapshot!
    (assoc (snapshot) :agenda {:review-delivery {"engineer" destination}} :comms {"phone" channel})
    "Review routing test"))

(defn plan! [subject]
  (f/create! (f/open! (str (random-uuid)) :mate) (assoc f/plan :outcome subject)))

(defn plans [] (goals/list-goals "engineer"))

(deftype Uncertain [attempts])
(extend Uncertain comm/Comm
  (assoc comm/defaults :send! (fn [this _]
                               (swap! (.-attempts this) inc)
                               (throw (ex-info "Lost response" {})))))

(defn fresh [run]
  (binding [registry/*registry* (atom (registry/fresh-registry))
            reviews/*clock* (Clock/fixed at ZoneOffset/UTC)]
    (f/fresh (fs/mem-fs)
      (fn []
        (f/configure! {:crew-goals true :goal-awareness true :goal-reviews {:lido true}})
        (install! route slot)
        (let [events (atom [])]
          (registry/register-instance! "phone" (memory/channel events))
          (plan! "Inspect secret lighthouse keys")
          (run events))))))
