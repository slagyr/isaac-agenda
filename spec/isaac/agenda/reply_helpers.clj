(ns isaac.agenda.reply-helpers
  (:require [gherclj.core :as g]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agenda.outbound-fixture :as d]
            [isaac.agenda.reply-fixture :as r]
            [isaac.agenda.reviews :as reviews]
            [isaac.agent.comm.memory :as memory]
            [isaac.agent.comm.registry :as registry]
            [isaac.agent.drive.request :as request]
            [isaac.agent.drive.tools-config :as tools]
            [isaac.agent.llm.api.grover :as grover]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [should should= should-contain should-not-contain]])
  (:import (java.time Clock ZoneOffset)))

(def later "2030-05-17T16:00:00Z")

(defn- restart [run]
  (binding [registry/*registry* (atom (registry/fresh-registry))
            reviews/*clock* (Clock/fixed d/at ZoneOffset/UTC)]
    (f/fresh (g/get :disk)
      (fn []
        (f/configure! {:crew-goals true :goal-awareness true})
        (d/install! d/route d/slot)
        (registry/register-instance! "phone" (memory/channel (g/get :events)))
        (run)))))

(defn sent! []
  (g/assoc! :disk (fs/mem-fs))
  (g/assoc! :events (atom []))
  (restart
    (fn []
      (d/plan! "Inspect sails")
      (d/plan! "Study charts")
      (g/assoc! :before (d/plans))
      (should= :sent (r/send-review!))
      (should= 1 (count @(g/get :events))))))

(defn- incoming! [input]
  (let [host (r/reply! input {})
        index (:module-index (d/snapshot))
        provider (grover/make "grover" {})
        render (fn [allowed]
                 (request/build-chat-request provider
                   {:crew "engineer" :model "test" :module-index index
                    :session-name (:session-key host) :request-id (:request-id host)
                    :transcript [{:type "message" :message {:role "user" :content input}}]
                    :tools (tools/active-tools provider allowed index)}))]
    (should-not-contain "Possible reply" (pr-str (render #{})))
    (should (r/denied? host))
    (let [message (pr-str (last (:messages (render #{"agenda__manage"}))))]
      (should-contain "Possible reply" message)
      (g/assoc! :message message))
    (g/assoc! :host host)
    host))

(defn question! []
  (restart #(g/assoc! :view (r/inspect! (incoming! "What were we planning again?")))))

(defn exact! []
  (let [expected (first (g/get :before))
        fields [:id :revision :outcome :wake :done-when :next-action]]
    (should= (select-keys expected fields) (select-keys (g/get :view) fields))))

(defn unchanged! []
  (restart #(should= (g/get :before) (d/plans)))
  (should= 1 (count @(g/get :events))))

(defn yes! [] (restart #(incoming! "Yes")))

(defn clarify! []
  (let [message (g/get :message)]
    (should-contain "Clarify" message)
    (doseq [hidden [d/phone "Inspect sails" "Study charts" (:wake f/plan)]]
      (should-not-contain hidden message))))

(defn- record! [input decision]
  (restart
    (fn []
      (let [host (incoming! input)
            plan (r/inspect! host)]
        (f/call! host (merge (select-keys plan [:id :revision]) decision))))))

(defn defer! []
  (record! "Remind me on Friday, May 17 at 16:00 UTC."
           {:op "revise" :review-at later :decision "Captain chose Friday"}))

(defn deferred! []
  (restart
    (fn []
      (let [[old other] (g/get :before)
            [current second-plan] (d/plans)
            fields [:id :wake :done-when :next-action :outcome :state]]
        (should= (select-keys old fields) (select-keys current fields))
        (should= later (:review-at current))
        (should= other second-plan)))))

(defn cancel! []
  (record! "Cancel that inspection." {:op "cancel" :decision "Captain cancelled the inspection"}))

(defn cancelled! []
  (restart
    (fn []
      (let [[work other] (d/plans)]
        (should= :cancelled (:state work))
        (should= (second (g/get :before)) other)))))

(defn stale! []
  (restart #(should (r/denied? (g/get :host))))
  (should= 1 (count @(g/get :events))))
