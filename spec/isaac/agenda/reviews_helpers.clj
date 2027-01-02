(ns isaac.agenda.reviews-helpers
  (:require [clojure.edn :as edn]
            [gherclj.core :as g]
            [isaac.agenda.cli]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agenda.reviews :as reviews]
            [isaac.agent.drive.request :as request]
            [isaac.agent.drive.tools-config :as tools]
            [isaac.agent.llm.api.grover :as grover]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.cli.api :as cli]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [should= should-contain should-not-contain]])
  (:import (java.time Clock Instant ZoneOffset)))

(def noon "2030-05-14T12:00:00Z")
(def outcome "Inspect the sails")

(defn- fresh [time run]
  (binding [reviews/*clock* (Clock/fixed (Instant/parse time) ZoneOffset/UTC)]
    (f/fresh (g/get :disk)
      (fn []
        (f/configure! {:crew-goals true :goal-awareness true :goal-reviews {:lido true}})
        (run)))))

(defn awaiting! []
  (g/assoc! :disk (fs/mem-fs))
  (fresh "2030-05-14T10:00:00Z"
    (fn []
      (f/create! (f/open! "deck" :captain)
                 (assoc f/plan :outcome outcome :review-at noon
                        :next-action "Read the log" :done-when ["Canvas checked"]))
      (turns/update-turn! (f/store) "deck" {:state :finished})
      (g/assoc! :before (goals/list-goals "engineer")))))

(defn- render [id time channel grant? input]
  (fresh time
    (fn []
      (let [host (f/open! id :captain)
            _ (turns/update-turn! (f/store) id {:input input :origin {:kind channel}})
            index (:module-index (loader/snapshot "Review test"))
            provider (grover/make "grover" {})
            tools (tools/active-tools provider (if grant? #{"agenda__manage"} #{}) index)
            entry {:type "message" :message {:role "user" :content input}}
            req (request/build-chat-request provider
                  {:crew "engineer" :model "test" :module-index index :request-id id
                   :session-name (:session-key host) :transcript [entry] :tools tools})]
        (turns/update-turn! (f/store) id {:state :finished})
        (pr-str (last (:messages req)))))))

(defn weather! []
  (g/assoc! :early (render "early" "2030-05-14T11:59:59.999Z" :lido true "Weather?"))
  (g/assoc! :exact (render "exact" noon :lido true "Weather?")))

(defn- reminder! [message]
  (should-contain "Review due" message)
  (should-contain outcome message)
  (should-contain (:wake f/plan) message)
  (should-not-contain "Read the log" message))

(defn boundary! []
  (should-not-contain outcome (g/get :early))
  (reminder! (g/get :exact)))

(defn unchanged! []
  (fresh noon #(should= (g/get :before) (goals/list-goals "engineer"))))

(defn- greeting [] (render "greeting" "2030-05-14T13:00:00Z" :lido true "Hello"))

(defn restart! [] (reminder! (render "first" noon :lido true "Hello")))
(defn quiet! [] (should-not-contain outcome (greeting)))

(defn outstanding! []
  (fresh noon
    (fn []
      (let [out (with-out-str (should= 0 (cli/run :agenda {:root "/ship" :_raw-args ["reviews" "engineer" "--edn"]})))
            rows (edn/read-string out)]
        (let [text (with-out-str (should= 0 (cli/run :agenda {:root "/ship" :_raw-args ["reviews" "engineer"]})))]
          (should-contain outcome text)
          (should-contain noon text)
          (should-not-contain ":review-at" text))
        (should= [outcome] (mapv :outcome rows))
        (should= noon (:offered-at (first rows)))))))

(defn ineligible! []
  (g/assoc! :group (render "group" "2030-05-14T12:01:00Z" :discord true "Hello"))
  (g/assoc! :denied (render "denied" "2030-05-14T12:02:00Z" :lido false "Hello")))

(defn omitted! []
  (doseq [message [(g/get :group) (g/get :denied)]]
    (should-not-contain outcome message)))

(defn available! [] (reminder! (greeting)))
