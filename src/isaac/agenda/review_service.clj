(ns isaac.agenda.review-service
  "Run the opted-in Agenda tasks on the shared daemon scheduler."
  (:require [isaac.agenda.outbound :as outbound]
            [isaac.agenda.investigations :as investigations]
            [isaac.agenda.reminders :as reminders]
            [isaac.foundation.nexus :as nexus]
            [isaac.foundation.reconfigurable :as life]
            [isaac.foundation.scheduler.runtime :as scheduler]))

(defn- stop! [running]
  (when-let [{:keys [scheduler ids]} @running]
    (reset! running nil)
    (doseq [id ids] (scheduler/cancel! scheduler id))))

(defn- start! [running slice]
  (when-let [runtime (nexus/get :scheduler)]
    (let [generation (random-uuid)]
      (reset! running {:scheduler runtime :generation generation :ids []})
      (doseq [[purpose check!] [[:review-delivery outbound/check!]
                               [:reminder-delivery reminders/check!]
                               [:investigations investigations/check!]]
              [crew route] (outbound/configured-routes slice purpose)
              :when (true? (:enabled route))]
        (let [cursor (atom nil)
              handler (fn [_]
                        (when (= generation (:generation @running))
                          (if (= purpose :investigations)
                            (check! crew (:clock runtime) cursor)
                            (check! crew (:clock runtime)))))
              id (scheduler/every! runtime 60000 handler {:coalesce :skip})]
          (swap! running update :ids conj id))))))

(deftype ReviewService [running]
  life/Reconfigurable
  (on-load [_ slice] (start! running slice))
  (on-config-change! [_ _ new-slice]
    (stop! running)
    (start! running new-slice))
  (on-unload [_ _] (stop! running)))

(defn make [_] (->ReviewService (atom nil)))
