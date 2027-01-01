(ns isaac.agenda.progress
  "Advance one explicitly authorized handoff on host events. No ambient worker or model calls."
  (:require [isaac.agenda.commitments :as commitments]
            [isaac.agenda.goal :as goal]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.handoff :as handoff]
            [isaac.agenda.journal :as j :refer [require!]]
            [isaac.agenda.wakes :as wakes]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.config.loader :as loader]))

(defn- permitted! [work host]
  (let [entry (handoff/source! work)
        route (get-in work [:handoff :route])]
    (require! (true? ((:allowed? host) route)))
    (when (= :open (:state entry))
      ;; A renegotiated promise requires a new explicit plan.
      (require! (and (= 1 (:revision entry))
                     (not (commitments/reached? ((:now host)) (:useful-until entry))))))
    entry))

(defn- check-request [{:keys [id revision inputs evidence handoff]} criterion]
  (let [uses (get-in handoff [:uses criterion])
        required (set uses)]
    {:id id :revision revision :ticket (str (random-uuid)) :criterion criterion :uses uses
     :inputs (select-keys inputs uses)
     :evidence (into {} (filter (fn [[_ proof]] (every? required (:uses proof))) evidence))}))

(defn- reserve! [crew work criterion]
  (let [k [:check (:id work) criterion]]
    (j/change! crew
      (fn [state]
        (let [existing (state k)]
          (if (and existing (goal/current? work existing))
            [nil [:pending existing]]
            (let [claim (check-request work criterion)]
              [{k (select-keys claim [:ticket :uses :revision :criterion])} [:check claim]])))))))

(defn- step! [crew id host]
  (turns/with-turn-lock (loader/root)
    (fn []
      (let [work (handoff/lookup! crew id)
            promise (permitted! work host)
            criterion (first (goal/remaining work))]
        (cond
          (not= :open (:state promise)) [:stop (:state promise)]
          (= :verified (:state work)) [:deliver work]
          (not= :open (:state work)) [:stop (:state work)]
          criterion (do (require! (fn? (:check! host))) (reserve! crew work criterion))
          :else [:review work])))))

(defn- accept! [crew id ticket finding host]
  (turns/with-turn-lock (loader/root)
    (fn []
      (let [work (handoff/lookup! crew id)
            criterion (first (goal/remaining work))
            claim (get (j/state crew) [:check id criterion])]
        (require! (and claim (= ticket (:ticket claim))
                       (= :open (:state (permitted! work host)))))
        (goals/submit! crew (assoc (dissoc claim :ticket) :op :evidence :id id :finding finding))))))

(defn- verify! [crew {:keys [id revision] :as work} host]
  ;; Keep review outside the lock. A changed plan or finding invalidates the result.
  (let [report ((:review! host) (select-keys work [:id :revision :outcome :inputs :done-when :evidence]))]
    (turns/with-turn-lock (loader/root)
      (fn []
        (let [latest (handoff/lookup! crew id)]
          (require! (and (= latest work) (= :open (:state (permitted! latest host)))))
          (goals/submit! crew {:op :verify :id id :revision revision :report report}))))))

(defn- prepare-delivery! [crew work host]
  (let [id (get-in work [:handoff :commitment])
        wake {:id id :revision 1 :source :agenda/handoff :match (:id work) :review-at (:review-at work)}]
    (turns/with-turn-lock (loader/root)
      (fn []
        (when (= :open (:state (permitted! work host)))
          (if-let [registered (get (j/state crew) [:wake id])]
            (require! (= wake (dissoc registered :signaled)))
            (wakes/register! crew wake host))
          (wakes/signal! crew :agenda/handoff (:id work) host))))))

(defn- deliver! [crew {:keys [handoff report] :as work} host]
  (require! (and (seq report) (fn? (:send! host))))
  (let [adapter {:sources #{:agenda/handoff} :now (:now host)
                 :allowed? (fn [entry] (= entry (permitted! work host)))
                 :send! (fn [_ key] ((:send! host) (:route handoff) report key))}]
    (prepare-delivery! crew work (assoc host :sources (:sources adapter)))
    (wakes/send! crew (:commitment handoff) adapter)))

(defn outstanding
  "Discover IDs on restart. The host must recheck permission when advancing each one."
  [crew]
  (turns/with-turn-lock (loader/root)
    (fn []
      (vec (for [work (goals/list-goals crew)
                 :when (and (:handoff work) (#{:open :verified} (:state work))
                            (try (= :open (:state (handoff/source! work)))
                                 (catch Exception _ false)))]
             (:id work))))))

(defn advance!
  "Call on acceptance, correction, resume or recovery. A pending check is never dispatched twice.
   The host implements authorized read-only checks and approves the final report."
  [crew id host]
  (loop []
    (let [[op value] (step! crew id host)]
      (case op
        :stop value
        :deliver (deliver! crew value host)
        :review (do (verify! crew value host) (recur))
        :pending {:state :pending :ticket (:ticket value)}
        :check (let [finding ((:check! host) value)]
                 (if (= :pending finding)
                   {:state :pending :ticket (:ticket value)}
                   (do (accept! crew id (:ticket value) finding host) (recur))))))))

(defn complete!
  "Trusted worker callback. Treat ticket and finding as private host data."
  [crew id ticket finding host]
  (accept! crew id ticket finding host)
  (advance! crew id host))
