(ns isaac.agenda.goal
  "Pure transitions for the private goals of one crew member."
  (:require [c3kit.apron.schema :as schema]
            [clojure.string :as str])
  (:import (java.time Instant)))

(defn- check! [ok reason]
  (when-not ok (throw (ex-info reason {}))))

(defn- text? [x] (and (string? x) (not (str/blank? x)) (<= (count x) 4096)))
(defn- labels? [xs]
  (and (vector? xs) (every? text? xs) (= (count xs) (count (set xs)))))

(def ^:private text {:type :string :validate text?})
(def ^:private labels {:type :ignore :validate labels?})
(def ^:private plan
  {:outcome text
   :done-when {:type :ignore :validate #(and (labels? %) (seq %))}
   :inputs {:type :ignore :validate #(and (map? %) (every? text? (keys %)) (every? text? (vals %)))}
   :next-action text
   :wake text
   :review-at {:type :string :validate #(try (Instant/parse %) true (catch Exception _ false))}
   :needs labels})

(def ^:private operations
  {:create   [(assoc plan :handoff {:type :ignore :validate map?}) [:outcome :done-when :next-action :wake :review-at]]
   :revise   [(assoc plan :decision text) [:revision :decision]]
   :evidence [{:criterion text :uses labels :finding text} [:revision :criterion :uses :finding]]
   :link     [{:commitment text} [:revision :commitment]]
   :pause    [{:decision text} [:revision :decision]]
   :resume   [{:decision text} [:revision :decision]]
   :cancel   [{:decision text} [:revision :decision]]
   :verify   [{:report text} [:revision]]})

(defn- validate! [{:keys [op id] :as event}]
  (let [[fields required] (operations op)
        specs (cond-> fields (not= op :create) (assoc :revision {:type :long :validate pos-int?}))
        payload (dissoc event :op :id)]
    (check! (and fields (text? id) (every? specs (keys payload))
                 (every? #(some? (get payload %)) required) (every? some? (vals payload)))
            "Invalid goal command")
    (assoc (schema/validate! (select-keys specs (keys payload)) payload) :op op :id id)))

(defn- check-needs! [goals id needs]
  (loop [pending (seq needs) seen #{}]
    (when-let [other (first pending)]
      (check! (and (not= other id) (contains? goals other)) "Missing or cyclic prerequisite")
      (if (seen other)
        (recur (next pending) seen)
        (recur (into (vec (next pending)) (:needs (goals other))) (conj seen other))))))

(defn current? [{:keys [inputs changed-at plan-revision revision]} {checked :revision uses :uses}]
  (and (<= plan-revision checked revision)
       (or (empty? inputs) (seq uses))
       (every? #(and (contains? inputs %) (<= (get changed-at % 1) checked)) uses)))

(defn remaining [{:keys [evidence done-when]}]
  (filterv #(not (contains? evidence %)) done-when))

(defn- revise [goal event]
  (let [next-plan (merge goal (select-keys event (keys plan)))
        revision (inc (:revision goal))
        reset? (some #(not= (get goal %) (get next-plan %)) [:outcome :done-when])
        changed (for [[k v] (:inputs next-plan) :when (not= v (get-in goal [:inputs k]))] k)
        updated (-> next-plan
                    (assoc :revision revision)
                    (cond-> reset? (assoc :plan-revision revision))
                    (update :changed-at merge (zipmap changed (repeat revision))))]
    (update updated :evidence #(into {} (filter (fn [[_ proof]] (current? updated proof))) %))))

(defn- create [goals {:keys [done-when inputs handoff] :as event}]
  (when handoff
    (let [{:keys [commitment route uses]} handoff]
      (check! (and (text? commitment) (not-any? #{commitment} (mapcat :commitments (vals goals)))
                   (map? route) (every? #(text? (get route %)) [:space :handle :contact])
                   (map? uses) (= (set done-when) (set (keys uses)))
                   (every? #(and (labels? %) (seq %)) (vals uses))
                   (= (set (keys inputs)) (set (mapcat identity (vals uses)))))
              "Incomplete or conflicting handoff")))
  (merge {:needs [] :inputs {} :revision 1 :plan-revision 1 :changed-at {}
          :state :open :commitments (if handoff [(:commitment handoff)] []) :evidence {}}
         (dissoc event :op)))

(defn- change [goals goal {:keys [op criterion commitment] :as event}]
  (case op
    :create (create goals event)
    (:pause :resume :cancel)
    (-> goal (assoc :state ({:pause :paused :resume :open :cancel :cancelled} op)) (update :revision inc))
    :revise (do
              (when (:handoff goal)
                (check! (and (empty? (select-keys event [:outcome :done-when :needs]))
                             (= (set (keys (:inputs goal))) (set (keys (:inputs event)))))
                        "Handoff checks and input names are fixed"))
              (revise goal event))
    :evidence
    (do
      (check! (and (some #{criterion} (:done-when goal)) (current? goal event)
                   (or (nil? (:handoff goal)) (= (set (:uses event)) (set (get-in goal [:handoff :uses criterion]))))
                   (>= (:revision event) (get-in goal [:evidence criterion :revision] 0)))
              "Evidence is outdated or does not cover a criterion")
      (assoc-in goal [:evidence criterion] (select-keys event [:finding :revision :uses])))
    :link
    (do
      (check! (nil? (:handoff goal)) "Handoff already has a promise")
      (check! (not-any? #{commitment} (mapcat :commitments (vals goals))) "Promise already linked")
      (update goal :commitments conj commitment))
    :verify
    (do
      (check! (every? #(= :verified (:state (goals %))) (:needs goal)) "Unfinished prerequisite")
      (check! (every? #(contains? (:evidence goal) %) (:done-when goal)) "Missing evidence")
      (check! (= (some? (:handoff goal)) (some? (:report event))) "Expected a checked handoff report")
      (cond-> (assoc goal :state :verified)
        (:handoff goal) (assoc :report (:report event))))))

(defn advance [goals command]
  (let [{:keys [id op revision needs] :as event} (validate! command)
        goal (goals id)]
    (if (= :create op)
      (check! (nil? goal) "Goal already exists")
      (check! (and (case op
                     :resume (= :paused (:state goal))
                     :cancel (#{:open :paused} (:state goal))
                     (= :open (:state goal)))
                   (or (= :evidence op) (= revision (:revision goal)))) "Unknown, closed or stale goal"))
    (when needs (check-needs! goals id needs))
    (assoc goals id (change goals goal event))))
