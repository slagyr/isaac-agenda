(ns isaac.agenda.wakes
  "Host-driven, one-shot wakes. No scheduler thread or model polling."
  (:require [isaac.agenda.commitments :as c]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.journal :as j :refer [require!]])
  (:import (java.time Instant)))

(defn- source! [host source]
  (require! (and (keyword? source) (contains? (:sources host) source))))

(defn- target [crew state id]
  (or (some #(when (= id (:id %)) %) (goals/list-goals crew))
      (c/current crew state id)))

(defn register! [crew {:keys [source id revision at match review-at] :as plan} host]
  (source! host source)
  (Instant/parse review-at)
  (if (= :clock source)
    (Instant/parse at)
    (j/segment! match))
  (j/change! crew
    (fn [state]
      (let [entry (target crew state id)
            k [:wake id]]
        (require! (and (= :open (:state entry)) (= revision (:revision entry))
                       (not= revision (:revision (state k)))))
        [{k (select-keys plan [:source :id :revision :at :match :review-at])} id]))))

(defn signal! [crew source match host]
  (source! host source)
  (j/segment! match)
  (require! (not= source :clock))
  (j/change! crew
    (fn [state]
      (let [updates (into {} (for [[[type id :as k] wake] state
                                   :when (and (= :wake type) (= source (:source wake))
                                              (= match (:match wake)) (not (:signaled wake))
                                              (not (state [:reminder id]))
                                              (= (:revision wake) (:revision (target crew state id))))]
                               [k (assoc wake :signaled ((:now host)))]))]
        [updates (count updates)]))))

(defn- blocked? [crew id]
  (some #(and (some #{id} (:commitments %)) (not= :verified (:state %))) (goals/list-goals crew)))

(defn review-at [state {:keys [id revision] :as entry}]
  (let [wake (state [:wake id])]
    (if (= revision (:revision wake)) (:review-at wake) (:review-at entry))))

(defn- inspect [crew state entry host now]
  (let [{:keys [id revision trigger-at due-at useful-until]} entry
        {:keys [source at signaled] :as wake} (state [:wake id])
        delivery (state [:delivery id])
        valid? (= revision (:revision wake))
        event-status (delay (if-let [resolve-event (:event-status host)]
                              (resolve-event state entry)
                              :disabled))
        status (cond
                 (not= :open (:state entry)) (:state entry)
                 (#{:started :unknown} (:state delivery)) :unknown
                 (c/reached? now useful-until) :expired
                 (not valid?) :unregistered
                 (not (contains? (:sources host) source)) :disabled
                 (and trigger-at (not (c/reached? now trigger-at))) :waiting
                 (:event entry) (if (and (= :ready @event-status) (blocked? crew id)) :blocked @event-status)
                 (not (if (= :clock source) (c/reached? now at) signaled)) :waiting
                 (blocked? crew id) :blocked
                 :else :ready)]
    {:id id :revision revision :state status
     :attempt (:attempt delivery)
     :overdue? (boolean (and (= :open (:state entry)) due-at
                             (.isAfter (Instant/parse now) (Instant/parse due-at))))
     :review? (boolean (and (= :open (:state entry))
                            (c/reached? now (review-at state entry))))}))

(defn status [crew id host]
  (j/change! crew (fn [state] [nil (inspect crew state (target crew state id) host ((:now host)))])))

(defn pending [crew host]
  (let [ids (for [[[kind id] _] (j/state crew) :when (= :wake kind)] id)]
    (mapv #(status crew % host) (distinct (concat ids (map :id (goals/list-goals crew)))))))

(defn- close-entry [entry op now]
  (c/transition entry (assoc (select-keys entry [:id :revision]) :op op) {:now now}))

(defn- claim! [crew id host]
  (j/change! crew
    (fn [state]
      (let [entry (c/current crew state id)
            now ((:now host))
            phase (:state (inspect crew state entry host now))]
        (case phase
          (:expired :missed) [{[:promise id] (close-entry entry phase now)} phase]
          :ready (do
                   (require! (and (fn? (:send! host)) (true? ((:allowed? host) entry))))
                   (let [attempt (str (random-uuid))
                         delivery {:state :started :at now :attempt attempt :revision (:revision entry)
                                   :key (str crew "/" id "/" (:revision entry))}]
                     [{[:delivery id] delivery} [entry delivery]]))
          [nil phase])))))

(defn reconcile! [crew id attempt outcome host]
  (j/change! crew
    (fn [state]
      (let [k [:delivery id] delivery (state k)
            entry (c/current crew state id)
            now ((:now host))]
        (require! (and (#{:started :unknown} (:state delivery))
                       (= attempt (:attempt delivery)) (= (:revision entry) (:revision delivery))
                       (#{:sent :retry :unknown} outcome)))
        [(cond-> {k (assoc delivery :state outcome :finished-at now)}
           (= :sent outcome) (assoc [:promise id] (close-entry entry :kept now)))
         outcome]))))

(defn send! [crew id host]
  (let [claim (claim! crew id host)]
    (if (keyword? claim) claim
        (let [[entry {:keys [attempt key]}] claim
              outcome (try
                        (if (and (not (c/reached? ((:now host)) (:useful-until entry)))
                                 (true? ((:allowed? host) entry)))
                          ((:send! host) entry key)
                          :retry)
                        (catch Exception _ :unknown))]
          (reconcile! crew id attempt (or (#{:sent :retry} outcome) :unknown) host)))))
