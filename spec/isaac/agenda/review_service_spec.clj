(ns isaac.agenda.review-service-spec
  (:require [isaac.agenda.outbound-fixture :as f]
            [isaac.agenda.reminder-fixture :as t]
            [isaac.agenda.reply-fixture :as r]
            [isaac.agent.comm.registry :as registry]
            [isaac.foundation.config.configurator :as configurator]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.foundation.scheduler.runtime :as scheduler]
            [speclj.core :refer [describe it should=]])
  (:import (java.util.concurrent TimeUnit)))

(describe "Outbound review service"
  (it "configures a personal clock independent of goal reminders and stops it on reload"
    (t/fresh
      (fn [events]
        (let [disk (fs/instance)
              address "captain@example.org"
              slot (assoc f/slot :comm/allow-to [address])
              route (assoc f/route :to address)
              _ (fs/spit disk "/ship/config/isaac.edn"
                         (pr-str {:defaults {:frequencies {:crew :engineer}}
                                  :crew {:engineer {:tools {:allow [:agenda/reminder]}}}
                                  :agenda {:reminder-delivery {:engineer route}}}))
              {:keys [config errors]} (loader/load-config-result {:root "/ship" :fs disk})
              cfg (assoc config :comms {"phone" slot})
              index (select-keys (:module-index cfg) [:isaac.agenda])
              registrations (configurator/declared-registries index)
              off (assoc-in cfg [:agenda :reminder-delivery :engineer :enabled] false)
              clock (atom (.minusSeconds t/noon 60))
              sched (scheduler/create {:clock #(deref clock) :pool-size 1})
              apply! (fn [old new]
                       (loader/set-snapshot! new "Personal reminder test")
                       (configurator/reconcile! {:root "/ship"} old new registrations))]
          (nexus/register! [:scheduler] sched)
          (try
            (should= [] errors)
            (should= route (get-in cfg [:agenda :reminder-delivery :engineer]))
            (apply! nil cfg)
            (should= 1 (count (scheduler/list-tasks sched)))
            (t/call! (r/reply! "Return keys" {:origin (assoc r/direct :handle address :chat-guid (str "any;-;" address))})
                     t/request)
            (reset! clock t/noon)
            (with-redefs [registry/*registry* registry/*registry*]
              (scheduler/tick! sched)
              (.get (.submit (:executor sched) ^Runnable (fn [])) 4 TimeUnit/SECONDS))
            (should= [address] (mapv #(get-in % [:record :imessage/target]) @events))
            (apply! cfg off)
            (should= [] (scheduler/list-tasks sched))
            (finally (scheduler/shutdown! sched)))))))

  (it "loads per-crew settings via the manifest and only schedules when enabled"
    (f/fresh
      (fn [events]
        (let [clock (atom (.minusSeconds f/at 60))
              sched (scheduler/create {:clock #(deref clock) :pool-size 1})
              root "/ship" disk (fs/instance)
              _ (fs/spit disk "/ship/config/isaac.edn"
                         (pr-str {:defaults {:frequencies {:crew :engineer}}
                                  :crew {:engineer {:agenda {:crew-goals true}}}
                                  :agenda {:review-delivery {:engineer f/route}}}))
              {:keys [config errors]} (loader/load-config-result {:root root :fs disk})
              cfg (assoc config :comms {"phone" f/slot})
              off (assoc-in cfg [:agenda :review-delivery :engineer :enabled] false)
              index (select-keys (:module-index cfg) [:isaac.agenda])
              registrations (configurator/declared-registries index)
              apply! (fn [old new]
                       (when new (loader/set-snapshot! new "Review reload"))
                       (configurator/reconcile! {:root root} old new registrations))]
          (nexus/register! [:scheduler] sched)
          (try
            (should= [] errors)
            (should= f/route (get-in cfg [:agenda :review-delivery :engineer]))
            (should= [[:agenda]] (mapv :path registrations))
            (apply! nil off)
            (should= [] (scheduler/list-tasks sched))
            (apply! off cfg)
            (should= 1 (count (scheduler/list-tasks sched)))
            (should= [] @events)
            (reset! clock f/at)
            (with-redefs [registry/*registry* registry/*registry*]
              (scheduler/tick! sched)
              (.get (.submit (:executor sched) ^Runnable (fn [])) 4 TimeUnit/SECONDS))
            (should= 1 (count @events))
            (apply! cfg off)
            (should= [] (scheduler/list-tasks sched))
            (apply! off cfg)
            (should= 1 (count (scheduler/list-tasks sched)))
            (apply! cfg nil)
            (should= [] (scheduler/list-tasks sched))
            (finally (scheduler/shutdown! sched))))))))
