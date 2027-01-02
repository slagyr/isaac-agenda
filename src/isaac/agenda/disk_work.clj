(ns isaac.agenda.disk-work
  "A sandbox storage check, one local decision and a separate verification pass."
  (:require [clojure.string :as str]
            [isaac.agenda.budget :as budget]
            [isaac.agenda.disk-space :as space]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.interests :as interests]
            [isaac.agenda.journal :as j :refer [require!]]
            [isaac.agenda.policy :as policy]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs])
  (:import (java.time Instant)))

(def criterion "Measure the requested free space in the authorized sandbox directories")

(defn- summary [{:keys [directories free-bytes min-free-bytes]}]
  (str "Available " free-bytes " bytes, required " min-free-bytes " bytes. "
       "Largest first — " (str/join ", " (map #(str (:directory %) " " (:bytes %) " bytes") directories)) "."))

(defn- measure [crew scope settings operation]
  (try
    (let [m (space/measure crew scope settings)
          label (case operation
                  "recheck-space" "Before cleanup. "
                  "verify-space" "After cleanup. "
                  "Initial check. ")]
      (assoc m :finding (str label (summary m)) :done? true))
    (catch Exception _
      ;; The read ended without a usable measurement. No effect is in doubt.
      {:done? true :reason :measurement :finding "Could not safely measure the sandbox directories."})))

(defn- scan! [crew {:keys [goal scope disk-policy]} host operation]
  (let [request {:goal goal :revision 1 :scope scope :effect :read :operation operation}
        result (budget/execute! crew request host (fn [_] (measure crew scope disk-policy operation)))]
    (when (:reason result)
      (throw (ex-info (:finding result) {:reason :measurement})))
    result))

(defn- verified! [crew id measurement]
  (goals/submit! crew {:op :evidence :id id :revision 1 :criterion criterion
                       :uses [] :finding (:finding measurement)})
  (goals/submit! crew {:op :verify :id id :revision 1})
  {:state :review})

(defn expired? [proposal now]
  (not (.isBefore now (Instant/parse (:expires-at proposal)))))

(defn- eligible? [state settings row]
  (and (contains? (get-in settings [:grants (:interest row) :approval]) :delete)
       (every? #(interests/allowed? state settings (assoc (select-keys row [:scope :interest]) :effect %))
               [:read :delete])))

(defn current [crew row]
  (let [{:keys [config errors]} (loader/load-config-result {:root (loader/root) :fs (fs/instance)})]
    (require! (empty? errors))
    (policy/matching-source config crew row)))

(defn decide! [crew number action token]
  (j/change! crew
    (fn [state]
      (let [[k row] (some (fn [[[kind :as k] row]]
                            (when (and (= kind :investigation) (= number (str (:number row)))) [k row]))
                          state)
            now (Instant/now)
            decision (case action "approve" :approved "decline" :declined)]
        (require! (and (= :approval (:state row)) (string? token) (= token (get-in row [:proposal :id]))))
        (when (= :approved decision)
          (require! (and (not (expired? (:proposal row) now))
                         (= 1 (:revision (budget/goal! crew (:goal row))))
                         (eligible? state (current crew row) row))))
        (let [updated (assoc row :state decision :decided-at (str now))]
          [{k updated} updated])))))

(defn- enough? [measurement]
  (>= (:free-bytes measurement) (:min-free-bytes measurement)))

(defn- sufficient? [{:keys [quota-bytes min-free-bytes]} {:keys [target used-bytes volume-free-bytes]}]
  (let [bytes (:bytes target 0)]
    (and (pos? bytes)
         (>= (+ (- quota-bytes used-bytes) bytes) min-free-bytes)
         (>= (+ volume-free-bytes bytes) min-free-bytes))))

(defn- public-measurement [m] (dissoc m :target :done? :finding))

(defn- inspect! [crew {:keys [disk-policy goal] :as row} host verifying?]
  (let [{:keys [target] :as m} (scan! crew row host (if verifying? "verify-space" "measure-space"))
        disposable (:disposable disk-policy)]
    (assoc
      (cond
        (and verifying? target) {:state :blocked :reason :changed}
        (enough? m) (verified! crew goal m)
        (or verifying? (not (sufficient? disk-policy m))) {:state :blocked :reason :space}
        (not (eligible? (j/state crew) ((:policy host)) row)) {:state :blocked :reason :denied}
        :else {:state :approval :target target
               :proposal {:id (str (random-uuid)) :path disposable :bytes (:bytes target)
                          :expires-at (str (.plusSeconds (Instant/parse ((:now host))) 3600))}})
      :measurement (public-measurement m))))

(defn- removal [{:keys [goal scope proposal]}]
  {:goal goal :revision 1 :scope scope :effect :delete :operation (:id proposal)})

(defn confirmed-removal? [state row]
  ;; Recover only the read after a durable receipt. A claim alone never permits replay.
  (and (= :claimed (:state row)) (= :approved (:phase row))
       (get-in state [[:attempt (state [:effect (removal row)])] :confirmed?])))

(defn- clean! [crew {:keys [scope proposal target disk-policy goal] :as row} host]
  (let [stale? #(expired? proposal (Instant/parse ((:now host))))
        request (removal row)
        authorized (assoc host :policy
                     (fn []
                       (let [live ((:policy host))]
                         (require! (and live (not (stale?))
                                        (eligible? (j/state crew) live row)))
                         (assoc live :approved #{request}))))]
    (if (stale?)
      {:state :blocked :reason :expired}
      (let [m (scan! crew row host "recheck-space")]
        (cond
          (not= target (:target m)) {:state :blocked :reason :changed :measurement (public-measurement m)}
          (enough? m) (assoc (verified! crew goal m) :measurement (public-measurement m))
          (not (sufficient? disk-policy m)) {:state :blocked :reason :space :measurement (public-measurement m)}
          :else
          (do (budget/execute! crew request authorized
                (fn [_] (space/remove-approved! crew scope disk-policy target)))
              {:state :verifying :removed? true}))))))

(defn advance! [crew row host]
  (case (:phase row)
    :queued (inspect! crew row host false)
    :approved (clean! crew row host)
    :verifying (inspect! crew row host true)))
