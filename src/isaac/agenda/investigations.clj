(ns isaac.agenda.investigations
  "Trusted failure ingress and private investigations. Sandbox cleanup requires an exact approval."
  (:require [clojure.string :as str]
            [isaac.agenda.budget :as budget]
            [isaac.agenda.disk-work :as disk]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.exec-timeouts :as timeouts]
            [isaac.agenda.interests :as interests]
            [isaac.agenda.journal :as j :refer [require!]]
            [isaac.agenda.policy :as policy]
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

(defn rows [state]
  (->> state
       (keep (fn [[[type] row]] (when (= :investigation type) row)))
       (sort-by :number)))

(defn- next-action [{:keys [state reason disk? removed?]}]
  (case state
    :queued "Wait for the next daemon check."
    :claimed "Inspect the claim if the worker stopped. Do not replay it automatically."
    :unknown (if disk? "Inspect the sandbox and any .agenda-hold- directory. Do not repeat cleanup."
                 "Inspect the adapter and token usage before authorizing any more work.")
    :approval "Review the file and choose approve or decline with the cleanup command."
    :declined "Cleanup declined. The space goal remains open for manual review."
    :approved "Awaiting a final permission and file check before cleanup."
    :verifying "Cleanup recorded. The next check will measure available space again."
    :review (cond
              removed? "Cleanup verified. Review space usage before retrying the job."
              disk? "Space is available. No cleanup was needed. Review the failed job."
              :else "Review the findings and decide whether to investigate further. No repair was attempted.")
    :acknowledged "Acknowledged. No further action scheduled."
    :dismissed "Dismissed. No further action scheduled."
    :promoting "Retry promotion with the same plan to finish linking the goal."
    :promoted "Inspect the follow-up goal. Promotion does not run any work."
    :blocked (case reason
               :changed "The target changed. Inspect it before making a new request."
               :expired "Approval expired. Submit a new report for a fresh measurement."
               :measurement (str (if removed? "Cleanup recorded. " "No cleanup ran. ")
                                 "Check sandbox directory access, links and scan limits before reporting again.")
               :space "Insufficient space. Inspect the workspace manually. No further cleanup will run."
               :budget "Review the remaining allowance before authorizing further analysis."
               :adapter "Check the configured analyzer and its token bounds."
               :approval "Ask the operator for a decision on the requested operation."
               "Check the interest, permissions and current goal before proceeding.")))

(defn result [state {:keys [goal] :as row}]
  (let [account (state [:account goal])]
    (assoc (dissoc row :analyzer :target :disk-policy :phase)
           :next-action (next-action row)
           :spent (:spent account 0) :findings (:findings account []))))

(defn results [crew]
  (let [state (j/state crew)]
    (mapv #(result state %) (rows state))))

(defn- live [crew row]
  (let [loaded (policy/matching-source (loader/snapshot "Agenda investigation") crew row)]
    ;; A pending reload cannot extend permission to inspect or change the workspace.
    (when (and loaded (or (not (:disk? row))
                          (try (= loaded (disk/current crew row)) (catch Exception _ false))))
      loaded)))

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
    (policy/investigation config crew scope)))

(defn report! [crew scope run reader]
  (doseq [id [crew scope run]] (j/segment! id))
  (let [settings (ingress-policy crew scope)
        k [:investigation scope run]]
    (require! (and (not (:timeout-source settings)) (nil? (permission (j/state crew) settings scope :read))))
    ;; Never wait for stdin with the shared turn lock held.
    (let [excerpt (excerpt! reader)]
      (require! (= settings (ingress-policy crew scope)))
      (j/change! crew
        (fn [state]
          (require! (nil? (permission state settings scope :read)))
          (if (state k)
            (do (require! (= excerpt (state [:report scope run]))) [nil :duplicate])
            [{[:report scope run] excerpt
              k (merge (select-keys settings [:interest :analyzer :disk-policy])
                       (when (and (:disk-policy settings) (= :storage (:category (triage/inspect excerpt []))))
                         {:disk? true})
                       {:state :queued :number (inc (count (rows state))) :scope scope :run run
                        :reported-at (str (Instant/now))})}
             :queued]))))))

(defn- timeout-policy [crew state now]
  (let [config (loader/snapshot "Agenda timeout source")
        settings (policy/investigation config crew timeouts/scope)
        last-check (state [:timeout-admission])]
    (when (and (:timeout-source settings)
               (nil? (permission state settings timeouts/scope :read))
               (or (nil? last-check)
                   (not (.isBefore now (.plusSeconds (Instant/parse last-check) 86400)))))
      settings)))

(defn- collect! [crew clock cursor]
  (let [now (clock)]
    (when-let [settings (timeout-policy crew (j/state crew) now)]
      (when-let [{:keys [at timeout-ms]} (timeouts/scan! cursor now)]
        (let [run (str "exec-" (.toEpochMilli at))
              k [:investigation timeouts/scope run]]
          (j/change! crew
            (fn [state]
              (when (and (= settings (timeout-policy crew state now)) (nil? (state k)))
                [{[:timeout-admission] (str now)
                  k {:scope timeouts/scope :run run :timeout-source true :interest (:interest settings)
                     :reported-at (str now) :observed-at (str at) :timeout-ms timeout-ms
                     :state :queued :number (inc (count (rows state)))}}
                 :queued]))))))))

(defn- key-of [row] [:investigation (:scope row) (:run row)])

(defn- ready [state now row]
  (cond
    (#{:queued :approved :verifying} (:state row)) row
    (and (= :approval (:state row)) (disk/expired? (:proposal row) now)) row
    (disk/confirmed-removal? state row) (assoc row :state :verifying :removed? true)))

(defn- claim! [crew clock]
  (j/change! crew
    (fn [state]
      (when-let [row (some (partial ready state (clock)) (rows state))]
        (let [k (key-of row)
              reason (if (= :approval (:state row))
                       :expired
                       (permission state (live crew row) (:scope row) :read))]
          (if reason
            [{k (assoc row :state :blocked :reason reason)} nil]
            (let [claimed (assoc row :phase (:state row) :state :claimed :started-at (str (clock)))]
              [{k claimed} claimed])))))))

(defn- persist! [crew row attrs]
  (j/change! crew
    (fn [state]
      (let [k (key-of row) current (state k)]
        ;; Verification may already have claimed the durable cleanup receipt.
        (when (and (= :claimed (:state current)) (= (:started-at row) (:started-at current))
                   (= (:phase row) (:phase current)))
          [{k (merge current attrs)} nil])))))

(def ^:private criterion "Record a failure assessment and a suggested check")

(defn- start! [crew {:keys [scope run interest] :as row} host]
  (let [outcome (cond
                  (:disk? row) (str "Confirm at least " (get-in row [:disk-policy :min-free-bytes])
                                    " bytes available for " scope " job " run)
                  (:timeout-source row) (str "Assess the host execution timeout at " (:observed-at row))
                  :else (str "Assess the failed " scope " job " run))
        command {:op :create :outcome outcome
                 :done-when [(if (:disk? row) disk/criterion criterion)]
                 :next-action (if (:disk? row) "Measure the permitted sandbox directories"
                                  "Check the supplied report within the authorized scope")
                 :wake "Operator review required for any further action"
                 :review-at ((:now host))}
        id (:id (goals/submit! crew command))]
    (persist! crew row {:goal id})
    (budget/open! crew id interest host)
    id))

(defn- inspect [crew {:keys [scope run interest number timeout-ms]}]
  (let [state (j/state crew)
        excerpt (state [:report scope run])
        previous (->> (rows state)
                      (filter #(and (= scope (:scope %)) (= interest (:interest %))
                                    (< (:number %) number) (:category %)))
                      (take-last 10))]
    (if timeout-ms
      (timeouts/assess timeout-ms previous)
      (assoc (triage/inspect excerpt previous) :excerpt excerpt))))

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
    (if (:disk? row)
      (persist! crew row (disk/advance! crew (assoc row :goal id) host))
      (do
        (goals/submit! crew {:op :evidence :id id :revision 1 :criterion criterion
                             :uses [] :finding (:finding local)})
        (goals/submit! crew {:op :verify :id id :revision 1})
        (persist! crew row {:state :review})))))

(defn- stop! [crew row failure]
  (let [state (j/state crew)
        account (state [:account (:goal (state (key-of row)))])
        reason (:reason (ex-data failure))]
    (persist! crew row
      (if (or (:pending account) (:uncertain account))
        {:state :unknown :reason :inspect}
        {:state :blocked :reason (if (#{:approval :budget :adapter :measurement} reason) reason :denied)}))))

(defn- process! [crew clock]
  (when-let [row (claim! crew clock)]
    (let [host {:now #(str (clock))
                :policy #(live crew row)
                :guard (fn [state policy request]
                         (nil? (permission state policy (:scope request) :read)))}]
      (try
        (if (= :queued (:phase row))
          (run-checks! crew row host)
          (persist! crew row (disk/advance! crew row host)))
        (catch Exception failure (stop! crew row failure))))))

(defn check!
  ([crew clock] (check! crew clock (atom nil)))
  ([crew clock cursor]
   (try
     (collect! crew clock cursor)
     (finally (process! crew clock)))))
