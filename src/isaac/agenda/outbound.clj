(ns isaac.agenda.outbound
  "One direct check-in per crew in a rolling day. Do not retry an uncertain send."
  (:require [isaac.agenda.journal :as journal]
            [isaac.agenda.reviews :as reviews]
            [isaac.agent.comm.allow :as allow]
            [isaac.agent.comm.protocol :as comm]
            [isaac.agent.comm.registry :as registry]
            [isaac.foundation.config.loader :as loader])
  (:import (java.time Instant)
           (java.security MessageDigest)
           (java.util Base64)))

(defn- email? [handle]
  (re-matches #"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}" handle))

(defn- destination [kind to]
  (when (string? to)
    (case kind
      "imessage" (when (or (re-matches #"\+[1-9][0-9]{7,14}" to) (email? to))
                   {:imessage/target to})
      "gchat" (when (email? to) {:gchat/to to})
      nil)))

(defn configured-routes [slice purpose]
  ;; Nested configuration maps may carry keyword or string crew keys.
  ;; Never pick a destination when both spellings name the same crew.
  (reduce-kv (fn [routes id route]
               (let [crew (if (keyword? id) (name id) id)]
                 (assoc routes crew (when-not (contains? routes crew) route))))
             {} (get slice purpose)))

(defn routes [slice] (configured-routes slice :review-delivery))

(defn direct-route [crew purpose]
  (let [config (loader/snapshot "Agenda direct delivery")
        {:keys [enabled comm to include-outcome jobs goal-events]} (get (configured-routes (:agenda config) purpose) crew)
        {:keys [crew-goals lido-owner]} (get-in config [:crew crew :agenda])
        slot (get-in config [:comms comm])
        target (destination (or (:type slot) comm) to)
        record (merge {:comm comm :crew crew :target to} target)]
    (when (and (true? enabled) (nil? lido-owner)
               (or (and (= purpose :review-delivery) (true? crew-goals))
                   (and (= purpose :reminder-delivery) (get-in config [:crew crew])))
               (string? comm) (map? slot) target
               (or (nil? (:crew slot)) (= crew (:crew slot)))
               (allow/allowed? slot record))
      (when-let [channel (registry/comm-for comm)]
        (cond-> {:channel channel :record record :include? (true? include-outcome)}
          (= :reminder-delivery purpose)
          (assoc :settings {:jobs jobs :goal-events (and (true? crew-goals) (true? goal-events))}))))))

(defn route [crew] (direct-route crew :review-delivery))

(defn- message [crew plan include?]
  (let [outcome (:outcome plan)
        subject (if (and include? (<= (count outcome) 160)
                         (not (re-find #"[\p{C}\p{Zl}\p{Zp}]" outcome)))
                  (str "“" outcome "”")
                  "a waiting goal")]
    (str crew " here. It's time to review " subject ". Should we revisit it or set another review date?")))

(defn- recent? [state now]
  (some (fn [[[kind] {:keys [delivery at]}]]
          (and (= :review kind) delivery (.isAfter (Instant/parse at) (.minusSeconds now 86400))))
        state))

(defn- claim! [crew clock expected]
  (journal/change! crew
    (fn [state]
      (let [now (clock)]
        (when (and (not (recent? state now)) (= expected (route crew)))
          (when-let [{:keys [key plan]} (first (remove :offer (reviews/due state (reviews/open-plans crew) now)))]
            (let [marker {:at (str now) :delivery :unknown :attempt (str (random-uuid))}]
              [{key marker} {:key key :marker marker :plan plan}])))))))

(defn- current? [crew clock expected {:keys [key marker plan]}]
  (journal/change! crew
    (fn [state]
      (let [current (some #(when (= (:id plan) (:id %)) %) (reviews/open-plans crew))
            valid? (and (= (:revision plan) (:revision current))
                        (= key (:key (first (reviews/due state [current] (clock)))))
                        (= expected (route crew)))]
        (when (= marker (state key))
          [(when-not valid? {key nil}) valid?])))))

(defn fingerprint [attempt value]
  (let [bytes (.getBytes (pr-str [attempt value]) "UTF-8")]
    (.encodeToString (Base64/getUrlEncoder) (.digest (MessageDigest/getInstance "SHA-256") bytes))))

(defn route-id [attempt record]
  (fingerprint attempt [(:comm record) (:target record) (if (:imessage/target record) :imessage :gchat)]))

(defn- confirm! [crew {:keys [key marker plan]} record result confirmed-at]
  (let [attempt (:attempt marker)
        receipt (cond-> {:confirmed-at (str confirmed-at) :revision (:revision plan) :route (route-id attempt record)}
                  (and (:gchat/to record) (string? (:target result)))
                  (assoc :space (fingerprint attempt (:target result)))
                  (string? (:marker result)) (assoc :thread (fingerprint attempt (:marker result))))]
    (journal/change! crew
      (fn [state]
        (when (= marker (state key))
          [{key (assoc marker :delivery :sent :receipt receipt)} :sent])))))

(defn check! [crew clock]
  (when-let [{:keys [channel record include?] :as expected} (route crew)]
    (when-let [{:keys [marker plan] :as claim} (claim! crew clock expected)]
      (let [out (assoc record :id (:attempt marker) :content (message crew plan include?))]
        (when (current? crew clock expected claim)
          ;; No I/O to the comm under the journal lock. A crash leaves :unknown.
          (let [result (try (comm/send! channel out) (catch Exception _ nil))]
            (if (true? (:ok result))
              (confirm! crew claim record result (clock))
              :unknown)))))))
