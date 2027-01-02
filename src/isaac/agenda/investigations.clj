(ns isaac.agenda.investigations
  "Trusted failure ingress and private, one-shot investigations. No chat turns or repair tools."
  (:require [clojure.string :as str]
            [isaac.agenda.budget :as budget]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.interests :as interests]
            [isaac.agenda.journal :as j :refer [require!]]
            [isaac.agenda.outbound :as outbound]
            [isaac.agenda.triage :as triage]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs])
  (:import (java.time Instant)))

(defn interest! [crew {:keys [op subject party id revision] :as args}]
  (case op
    :create (do (require! (= #{:op :subject :party} (set (keys args))))
                (interests/create! crew subject party))
    (:pause :resume) (do (require! (= #{:op :id :revision} (set (keys args))))
                         (interests/edit! crew id revision {:paused? (= :pause op)}))))

(defn- rows [state]
  (->> state
       (keep (fn [[[type] row]] (when (= :investigation type) row)))
       (sort-by :number)))

(defn- next-action [{:keys [state reason]}]
  (case state
    :queued "Wait for the next daemon check."
    :claimed "Inspect the claim if the worker stopped. Do not replay it automatically."
    :unknown "Inspect the adapter and token usage before authorizing any more work."
    :review "Review the findings and decide whether to investigate further. No repair was attempted."
    :blocked (case reason
               :budget "Review the remaining allowance before authorizing further analysis."
               :adapter "Check the configured analyzer and its token bounds."
               :approval "Ask the operator for a decision on the requested operation."
               "Check the interest, permissions and current goal before proceeding.")))

(defn results [crew]
  (let [state (j/state crew)]
    (mapv (fn [{:keys [goal] :as row}]
            (let [account (state [:account goal])]
              (assoc (dissoc row :analyzer)
                     :next-action (next-action row)
                     :spent (:spent account 0) :findings (:findings account []))))
          (rows state))))

(defn- policy [config crew scope]
  (let [routes (outbound/configured-routes (:agenda config) :investigations)
        {:keys [enabled sources]} (get routes crew)
        interest (get sources scope)
        settings (get-in config [:crew crew :agenda])
        grant (get-in settings [:grants interest])]
    (when (and (true? enabled) (string? interest) (= scope (:scope grant))
               (pos-int? (:limit grant)) (pos-int? (:daily settings)) (set? (:approval grant)))
      {:interest interest :analyzer (:analyzer grant)
       :grants {interest grant} :daily (:daily settings)})))

(defn- live [crew {:keys [scope interest analyzer]}]
  (let [current (policy (loader/snapshot "Agenda investigation") crew scope)]
    (when (and (= interest (:interest current)) (= analyzer (:analyzer current))) current)))

(defn- permission [state policy scope effect]
  (let [interest (:interest policy)]
    (cond
      (not (interests/allowed? state policy {:interest interest :scope scope :effect effect})) :denied
      (contains? (get-in policy [:grants interest :approval]) effect) :approval)))

(defn- excerpt! [reader]
  (let [text (loop [s (StringBuilder.)]
               (require! (<= (.length s) 4096))
               (let [n (.read reader)]
                 (if (= -1 n) (str s) (recur (.append s (char n))))))]
    (require! (not (str/blank? text)))
    text))

(defn- ingress-policy [crew scope]
  (let [{:keys [config errors]} (loader/load-config-result {:root (loader/root) :fs (fs/instance)})]
    (require! (empty? errors))
    (policy config crew scope)))

(defn report! [crew scope run reader]
  (doseq [id [crew scope run]] (j/segment! id))
  (let [settings (ingress-policy crew scope)
        k [:investigation scope run]]
    (require! (nil? (permission (j/state crew) settings scope :read)))
    ;; Never wait for stdin with the shared turn lock held.
    (let [excerpt (excerpt! reader)]
      (require! (= settings (ingress-policy crew scope)))
      (j/change! crew
        (fn [state]
          (require! (nil? (permission state settings scope :read)))
          (if (state k)
            (do (require! (= excerpt (state [:report scope run]))) [nil :duplicate])
            [{[:report scope run] excerpt
              k (merge (select-keys settings [:interest :analyzer])
                       {:state :queued :number (inc (count (rows state))) :scope scope :run run
                        :reported-at (str (Instant/now))})}
             :queued]))))))

(defn- key-of [row] [:investigation (:scope row) (:run row)])

(defn- claim! [crew clock]
  (j/change! crew
    (fn [state]
      (when-let [row (first (filter #(= :queued (:state %)) (rows state)))]
        (let [k (key-of row)
              reason (permission state (live crew row) (:scope row) :read)]
          (if reason
            [{k (assoc row :state :blocked :reason reason)} nil]
            (let [claimed (assoc row :state :claimed :started-at (str (clock)))]
              [{k claimed} claimed])))))))

(defn- persist! [crew row attrs]
  (j/change! crew
    (fn [state]
      (let [k (key-of row) current (state k)]
        (require! (and (= :claimed (:state current)) (= (:started-at row) (:started-at current))))
        [{k (merge current attrs)} nil]))))

(def ^:private criterion "Record a failure assessment and a suggested check")

(defn- start! [crew {:keys [scope run interest] :as row} host]
  (let [command {:op :create :outcome (str "Assess the failed " scope " job " run)
                 :done-when [criterion] :next-action "Check the supplied report within the authorized scope"
                 :wake "Operator review required for any further action"
                 :review-at ((:now host))}
        id (:id (goals/submit! crew command))]
    (persist! crew row {:goal id})
    (budget/open! crew id interest host)
    id))

(defn- inspect [crew {:keys [scope run interest number]}]
  (let [state (j/state crew)
        excerpt (state [:report scope run])
        previous (->> (rows state)
                      (filter #(and (= scope (:scope %)) (= interest (:interest %))
                                    (< (:number %) number) (:category %)))
                      (take-last 10))]
    (assoc (triage/inspect excerpt previous) :excerpt excerpt)))

(defn- run-checks! [crew {:keys [scope analyzer] :as row} host]
  (let [id (start! crew row host)
        request {:goal id :revision 1 :scope scope}
        local (budget/execute! crew (assoc request :operation "read-report" :effect :read) host
                (fn [_] (inspect crew row)))]
    (persist! crew row (select-keys local [:category :occurrences]))
    (when analyzer
      (when-let [reason (permission (j/state crew) (live crew row) scope :model)]
        (throw (ex-info "Assessment requires authorization" {:reason reason})))
      (triage/analyze! crew (assoc request :operation "assess-report" :effect :model)
                       host analyzer (:excerpt local) (:finding local)))
    (goals/submit! crew {:op :evidence :id id :revision 1 :criterion criterion
                         :uses [] :finding (:finding local)})
    (goals/submit! crew {:op :verify :id id :revision 1})
    (persist! crew row {:state :review})))

(defn- stop! [crew row failure]
  (let [state (j/state crew)
        account (state [:account (:goal (state (key-of row)))])
        reason (:reason (ex-data failure))]
    (persist! crew row
      (if (or (:pending account) (:uncertain account))
        {:state :unknown :reason :inspect}
        {:state :blocked :reason (if (#{:approval :budget :adapter} reason) reason :denied)}))))

(defn check! [crew clock]
  (when-let [row (claim! crew clock)]
    (let [host {:now #(str (clock))
                :policy #(live crew row)
                :guard (fn [state policy request]
                         (nil? (permission state policy (:scope request) :read)))}]
      (try
        (run-checks! crew row host)
        (catch Exception failure (stop! crew row failure))))))
