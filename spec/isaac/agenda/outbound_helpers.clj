(ns isaac.agenda.outbound-helpers
  (:require [gherclj.core :as g]
            [isaac.agenda.outbound-fixture :as f]
            [isaac.agenda.review-service :as service]
            [isaac.agenda.reviews :as reviews]
            [isaac.agent.comm.registry :as registry]
            [isaac.foundation.nexus :as nexus]
            [isaac.foundation.reconfigurable :as life]
            [isaac.foundation.scheduler.runtime :as scheduler]
            [speclj.core :refer [should= should-contain should-not-contain]]))

(defn ready! [] (g/assoc! :route f/route))

(defn- cycle! [now]
  (let [runtime (scheduler/create {:clock (constantly now)})
        instance (service/make {})
        slice {:review-delivery {"engineer" (g/get :route)}}]
    (nexus/register! [:scheduler] runtime)
    (try
      (life/on-load instance slice)
      (let [[task] (scheduler/list-tasks runtime)]
        (should= :interval (get-in task [:trigger :kind]))
        ((:handler task) {:now now}))
      (finally
        (life/on-unload instance slice)
        (scheduler/shutdown! runtime)))))

(defn- exercise! [setup]
  (f/fresh
    (fn [events]
      (g/assoc! :before (f/plans))
      (setup)
      (g/assoc! :events @events)
      (g/assoc! :after (f/plans))
      (g/assoc! :due (reviews/outstanding "engineer"))
      (g/assoc! :repeat (reviews/offer! "engineer" "next" (f/plans))))))

(defn due! []
  (exercise! #(cycle! f/at)))

(defn delivered! []
  (let [events (g/get :events)
        record (:record (first events))]
    (should= 1 (count events))
    (should= f/phone (:imessage/target record))
    (should-contain "review" (:content record))
    (should-not-contain "lighthouse" (pr-str record))
    (should-not-contain "captain" (pr-str record))
    (should= :sent (:delivery (first (g/get :due))))))

(defn unchanged! []
  (should= (g/get :before) (g/get :after))
  (should= nil (g/get :repeat)))

(defn lost! []
  (exercise!
    (fn []
      (let [attempts (atom 0)]
        (registry/register-instance! "phone" (f/->Uncertain attempts))
        (cycle! f/at)
        (cycle! (.plusSeconds f/at 90000))
        (g/assoc! :attempts @attempts)))))

(defn uncertain! []
  (should= 1 (g/get :attempts))
  (should= :unknown (:delivery (first (g/get :due))))
  (unchanged!))

(defn blocked! []
  (exercise!
    (fn []
      (f/install! f/route (assoc f/slot :comm/allow-to []))
      (cycle! f/at))))

(defn available! []
  (should= [] (g/get :events))
  (should= nil (:offered-at (first (g/get :due))))
  (should-contain "Review due" (g/get :repeat)))
