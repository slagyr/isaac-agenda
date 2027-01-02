(ns isaac.agenda.investigation-review-fixture
  (:require [isaac.agenda.awareness :as awareness]
            [isaac.agenda.investigation-fixture :as f]
            [isaac.agenda.manage-fixture :as m]
            [isaac.agent.turn.store :as turns]))

(def plan (assoc m/plan :effects #{:read} :limit 0))
(def pending ["investigations" "engineer" "--pending"])
(defn args [action] ["review" "engineer" "1" action])
(defn decide! [action] (f/command (args action) (if (= action "promote") (pr-str plan) "")))
(defn ready! [id]
  (f/configure! id f/grant)
  (f/report! "build-42")
  (f/tick!))

(defn enable! [channels]
  (m/configure! {:crew-goals true :goal-awareness true :investigation-reviews channels}))

(defn turn! [id origin from]
  (let [host (m/open! id :captain)]
    (turns/update-turn! (m/store) id {:origin origin :from from :input "Hello"})
    (assoc host :crew "engineer")))

(defn local! [id]
  (awareness/note (turn! id {:kind :cli} {:kind :cli})))
