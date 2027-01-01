(ns isaac.agenda.assignments
  "Trusted host only. A helper receives a projection and may return a finding."
  (:require [clojure.string :as str]
            [isaac.agenda.budget :as budget]
            [isaac.agenda.commitments :as c]
            [isaac.agenda.journal :as j :refer [require!]]))

(defn- text? [x] (and (string? x) (not (str/blank? x)) (<= (count x) 4096)))

(defn- phase [crew {:keys [state work]} {:keys [active? now authorized?]}]
  (let [{:keys [goal revision helper by]} work]
    (cond
      (not (#{:open :missed} state)) state
      (not (and (true? (active? crew)) (true? (active? helper)))) :retired
      (or (= state :missed) (c/reached? (now) by)) :missed
      (not (true? (authorized? crew work))) :denied
      (not= revision (try (:revision (budget/goal! crew goal)) (catch Exception _ nil))) :stale
      :else :open)))

(defn share! [crew {:keys [goal helper task evidence] :as work} host]
  (j/segment! helper)
  (require! (and (not= helper crew) (text? task)
                 (= #{:goal :revision :helper :task :evidence :by} (set (keys work)))
                 (string? (:by work)) (vector? evidence) (<= (count evidence) 16) (every? text? evidence)))
  (j/change! crew
    (fn [state]
      (let [id (str (random-uuid))
            row {:state :open :work work :account (budget/account-id state goal)}]
        (require! (= :open (phase crew row host)))
        [{[:assignment id] row} id]))))

(defn status [crew id host]
  (j/change! crew
    (fn [state]
      (let [k [:assignment id] row (state k) current (phase crew row host)]
        (require! row)
        [(when (and (not= current (:state row)) (#{:retired :missed} current))
           {k (assoc row :state current)})
         current]))))

(defn- access! [state crew id helper host]
  (let [{:keys [work account] :as row} (state [:assignment id])]
    (require! (and row (= helper (:helper work)) (= :open (phase crew row host))
                   (= account (budget/account-id state (:goal work)))))
    row))

(defn view! [crew id helper host]
  (j/change! crew
    (fn [state]
      [nil (select-keys (:work (access! state crew id helper host)) [:task :evidence :by])])))

(defn work! [crew id helper request host invoke]
  (let [row (access! (j/state crew) crew id helper host)]
    (require! (and (= :model (:effect request))
                   (= (select-keys (:work row) [:goal :revision]) (select-keys request [:goal :revision]))))
    (budget/execute! crew request host
      (fn [bounded]
        (let [result (invoke (assoc bounded :assignment (view! crew id helper host)))]
          (select-keys result [:tokens]))))))

(defn revoke! [crew id]
  (j/change! crew
    (fn [state]
      (let [k [:assignment id] row (state k)]
        (require! (= :open (:state row)))
        [{k (assoc row :state :revoked)} :revoked]))))

(defn complete! [crew id helper finding host]
  (require! (text? finding))
  (j/change! crew
    (fn [state]
      (let [row (access! state crew id helper host)]
        [{[:assignment id] (assoc row :state :completed :finding finding)} nil])))
  (when-let [notify! (:notify! host)]
    (try (notify! {:event :agenda/completed :id id})
         (catch Exception _ nil)))
  :completed)
