(ns isaac.agenda.investigation-review
  "Local operator decisions. Promotion reserves one goal identity before crossing journals."
  (:require [clojure.string :as str]
            [isaac.agenda.goal :as goal]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.interests :as interests]
            [isaac.agenda.investigations :as investigations]
            [isaac.agenda.journal :as j :refer [require!]]
            [isaac.agenda.policy :as policy]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs])
  (:import (java.time Instant)))

(defn- source! [state number]
  (let [row (some #(when (= number (:number %)) %) (investigations/rows state))]
    (require! row)
    [:investigation (:scope row) (:run row)]))

(defn- decide! [crew number decision]
  (j/change! crew
    (fn [state]
      (let [k (source! state number) row (state k)]
        (require! (or (= :review (:state row)) (= decision (:state row))))
        (if (= decision (:state row))
          [nil (investigations/result state row)]
          (let [saved (assoc row :state decision :reviewed-at (str (Instant/now)))]
            [{k saved} (investigations/result state saved)]))))))

(defn- authorize! [crew state {:keys [goal scope interest] :as row} {:keys [effects limit]}]
  (let [{:keys [config errors]} (loader/load-config-result {:root (loader/root) :fs (fs/instance)})
        settings (policy/matching-source config crew row)
        grant (get-in settings [:grants interest])
        account (state [:account goal])]
    (require! (and (empty? errors) settings
                   (= interest (:interest account)) (not (:pending account)) (not (:uncertain account))
                   (or (and (= #{:read} effects) (= 0 limit))
                       (and (= #{:read :model} effects) (pos-int? limit) (some? (:analyzer settings))))
                   (<= (+ (:spent account) limit) (:limit grant))
                   (<= limit (:daily settings))
                   (every? #(and (not (contains? (:approval grant) %))
                                 (interests/allowed? state settings {:interest interest :scope scope :effect %}))
                           effects)))))

(defn- reserve! [crew number plan]
  ;; Persist the decision and its goal ID before publishing a goal. Competing decisions
  ;; cannot win once this entry is durable, even if the second transaction is interrupted.
  (j/change! crew
    (fn [state]
      (let [k (source! state number)
            row (state k)
            key [:promotion number]
            prior (state key)]
        (if prior
          (do (require! (= plan (:plan prior))) [nil (:state row)])
          (let [parent (:goal row)
                id (str (random-uuid))
                command (assoc (dissoc plan :effects :limit) :op :create :id id :needs [parent])]
            (require! (and (= :review (:state row))
                           (= (set (keys plan)) #{:outcome :done-when :next-action :wake :review-at :effects :limit})
                           (some #(and (= parent (:id %)) (= :verified (:state %))) (goals/list-goals crew))))
            (authorize! crew state row plan)
            (goal/advance {parent {:state :verified}} command)
            [{k (assoc row :state :promoting :follow-up id)
              key {:source k :command command :plan plan}
              [:paying id] parent}
             :promoting]))))))

(defn- promote! [crew number plan]
  (reserve! crew number plan)
  (j/change! crew
    (fn [state]
      (let [{:keys [source]} (state [:promotion number])
            {:keys [goal] :as row} (state source)]
        (if (= :promoted (:state row))
          [nil (investigations/result state row)]
          (let [account (state [:account goal])
                saved (merge row (select-keys plan [:limit :effects])
                             {:state :promoted :reviewed-at (str (Instant/now))})
                bounds {:number number :effects (:effects plan) :ceiling (+ (:spent account) (:limit plan))}]
            (require! (= :promoting (:state row)))
            (authorize! crew state row plan)
            (goals/materialize-follow-up! crew number)
            [{source saved [:account goal] (assoc account :follow-up bounds)}
             (investigations/result state saved)]))))))

(defn review! [crew number action plan]
  (let [n (when (and (string? number) (re-matches #"[1-9][0-9]*" number)) (parse-long number))]
    (require! n)
    (case action
      "acknowledge" (decide! crew n :acknowledged)
      "dismiss" (decide! crew n :dismissed)
      "promote" (promote! crew n plan))))

(defn- eligible? [{:keys [origin from session parent] :as turn} {:keys [cli lido-owner]}]
  (and (nil? parent) (nil? (:for turn))
       (or (and (true? cli) (= {:kind :cli} origin) (= {:kind :cli} from))
           (and (string? lido-owner) (not (str/blank? lido-owner))
                (str/starts-with? session "lido-") (= {:kind :lido} origin)
                (= {:kind :http :id (keyword (j/segment! lido-owner))} from)))))

(defn offer! [crew turn channels]
  (when (eligible? turn channels)
    (j/change! crew
      (fn [state]
        (let [key [:investigation-notice (:id turn)]
              prior (state key)
              pending (filter #(#{:review :approval} (:state %)) (investigations/rows state))
              numbers (if prior
                        (filter prior (map :number pending))
                        (remove #(state [:noticed %]) (map :number pending)))]
          (when (seq numbers)
            [(when-not prior
               (into {key (set numbers)} (map (fn [n] [[:noticed n] (:id turn)]) numbers)))
             "An investigation awaits local review. Mention the pending review briefly. No permission to start work or send messages."]))))))
