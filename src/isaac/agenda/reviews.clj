(ns isaac.agenda.reviews
  "Review dates invite consideration only. An offer records request assembly, never delivery."
  (:require [isaac.agenda.goals :as goals]
            [isaac.agenda.journal :as journal]
            [isaac.agenda.manage :as manage]
            [isaac.agenda.wakes :as wakes])
  (:import (java.time Clock Instant)))

(def ^:dynamic *clock* (Clock/systemUTC))

(defn open-plans [crew]
  (filterv #(and (= :open (:state %)) (manage/standalone? crew %)) (goals/list-goals crew)))

(defn due [state plans now]
  (sort-by :at
    (for [plan plans
          :let [at (Instant/parse (wakes/review-at state plan))
                key [:review (:id plan) (str at)]]
          :when (not (.isAfter at now))]
      {:plan plan :at at :key key :offer (state key)})))

(defn- text [{:keys [at plan]}]
  (let [note (str "Review due " at " — " (:outcome plan)
                  "\nWait condition — " (:wake plan)
                  "\nCheck-in only. No authorization to start work.")]
    (when (<= (count note) 512) note)))

(defn outstanding [crew]
  (journal/change! crew
    (fn [state]
      [nil (mapv (fn [{:keys [plan at offer] :as review}]
                   (cond-> (assoc (select-keys plan [:id :revision :outcome :wake])
                                  :review-at (str at) :offered-at (:at offer) :fits? (boolean (text review)))
                     (:delivery offer) (assoc :delivery (:delivery offer))))
                 (due state (open-plans crew) (Instant/now *clock*)))])))

(defn- prior-key [state request-id]
  (some (fn [[[kind :as key] marker]]
          (when (and (= :review kind) (= request-id (:turn marker))) key))
        state))

(defn offer!
  "Caller holds the turn lock from checking access through reading the current plans."
  [crew request-id plans]
  (journal/change! crew
    (fn [state]
      (let [now (Instant/now *clock*)
            prior (prior-key state request-id)
            candidates (due state plans now)
            selected (some (fn [{:keys [key offer] :as row}]
                             (when (and (if prior (= prior key) (nil? offer)) (text row)) row))
                           candidates)]
        [(when (and selected (nil? prior))
           {(:key selected) {:turn request-id :at (str now)}})
         (some-> selected text)]))))
