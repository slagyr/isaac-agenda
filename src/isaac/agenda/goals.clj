(ns isaac.agenda.goals
  "Private per-crew journals. Each successful command publishes one immutable event."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [isaac.agenda.capture :as capture]
            [isaac.agenda.goal :as goal]
            [isaac.agenda.journal :as journal]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs])
  (:import (java.time Instant)))

(defn- directory [root crew]
  (when (str/blank? root) (throw (ex-info "Missing Agenda root" {})))
  (str root "/agenda/" (capture/segment! crew) "/goals"))

(defn- apply-event [goals {:keys [owner command] :as event}]
  (let [id (:id command)]
    (-> (goal/advance goals command)
        (assoc-in [id :owner] owner)
        (update-in [id :history] (fnil conj []) event))))

(defn- read-event [filesystem path owner number]
  (let [entry (edn/read-string (fs/slurp filesystem path))]
    (when-not (and (= owner (:owner entry)) (= number (:number entry)))
      (throw (ex-info "Inconsistent Agenda goal history" {})))
    entry))

(defn- load-goals [filesystem dir owner]
  (let [files (filter #(str/ends-with? % ".edn") (fs/children filesystem dir))
        size (count files)]
    {:number (inc size)
     :goals (reduce (fn [goals n]
                      (apply-event goals (read-event filesystem (str dir "/" n ".edn") owner n)))
                    {} (range 1 (inc size)))}))

(defn list-goals [crew]
  (let [root (loader/root)
        dir (directory root crew)]
    (turns/with-turn-lock root
      #(->> (load-goals (fs/instance) dir crew)
            :goals vals (sort-by (comp :number first :history)) vec))))

(defn standalone? [crew work]
  (and (= crew (:owner work))
       (not (:handoff work)) (empty? (:commitments work))
       (empty? (:needs work)) (empty? (:inputs work))
       (some? (:turn (first (:history work))))))

(defn check-turn! [filesystem root crew {:keys [request-id session-key]}]
  (let [turn (turns/read-turn (turns/file-store filesystem root) (capture/segment! request-id))]
    (when-not (and (= request-id (:id turn)) (= :running (:state turn))
                   (or (nil? (:crew turn)) (= crew (:crew turn)))
                   (string? session-key) (not (str/blank? session-key)) (= session-key (:session turn)))
      (throw (ex-info "Goal requires a matching active turn" {})))
    turn))

(defn- creation-retry [goals turn command]
  (when (and turn (= :create (:op command)))
    (some (fn [goal]
            (let [first-event (first (:history goal))]
              (when (and (= turn (:turn first-event))
                         (= command (dissoc (:command first-event) :id)))
                goal)))
          (vals goals))))

(defn- append! [filesystem dir crew journal command host]
  (let [{:keys [goals number]} journal
        command (if (and (= :create (:op command)) (nil? (:id command))) (assoc command :id (str (random-uuid))) command)
        event (cond-> {:owner crew :command command :at (str (Instant/now)) :number number}
                host (assoc :turn (:request-id host) :session (:session-key host)))
        updated (apply-event goals event)
        path (str dir "/" number ".edn")]
    (capture/publish! filesystem path event)
    (when-not (= event (read-event filesystem path crew number))
      (throw (ex-info "Unconfirmed goal event" {})))
    (get updated (:id command))))

(defn materialize-follow-up!
  "Recover a creation reserved in the investigation journal, including a crash after the goal write."
  [crew number]
  (let [root (loader/root) dir (directory root crew)]
    (turns/with-turn-lock root
      (fn []
        (let [disk (fs/instance)
              {:keys [command]} (get (journal/state crew) [:promotion number])
              {:keys [goals] :as log} (load-goals disk dir crew)]
          (journal/require! (and (= :create (:op command)) (:id command)))
          (if-let [existing (get goals (:id command))]
            (do (journal/require! (= command (:command (first (:history existing)))))
                existing)
            (append! disk dir crew log command nil)))))))

(defn submit!
  "Apply a command from the local operator or an authorized host. Host context is never model input."
  ([crew command] (submit! crew command nil))
  ([crew command host]
   (let [root (loader/root)
         dir (directory root crew)
         filesystem (fs/instance)]
     (when (and (= :create (:op command)) (contains? command :id))
       (throw (ex-info "Goal IDs are assigned by the host" {})))
     (turns/with-turn-lock root
       (fn []
         (when host (check-turn! filesystem root crew host))
         (when (and (:handoff command) (not host))
           (throw (ex-info "A handoff requires a host turn" {})))
         (when (and (= :link (:op command))
                    (not-any? #(= (:commitment command) (:id %)) (capture/open-promises filesystem root crew)))
           (throw (ex-info "Unknown open promise" {})))
         (let [journal (load-goals filesystem dir crew)]
           (or (creation-retry (:goals journal) (:request-id host) command)
               (append! filesystem dir crew journal command host))))))))

(def ^:private plan-fields
  (let [text {:type "string" :minLength 1 :maxLength 4096}]
    {"outcome" text
     "done-when" {:type "array" :items text :minItems 1 :description "Distinct checks required for completion."}
     "next-action" text
     "wake" (assoc text :description "The event, person or time to wait for.")
     "review-at" (assoc text :description "Review instant with date, time and UTC offset.")}))

(defn- create-from-turn! [args]
  (let [fields (dissoc args "caller_crew" "request_id" "session_key")
        names (into {} (for [k (keys plan-fields)] [k (keyword k)]))
        plan (update-keys fields #(get names % %))]
    (when-not (and (= (count fields) (count plan-fields)) (= (set (vals names)) (set (keys plan))))
      (throw (ex-info "Invalid goal fields" {})))
    (let [host {:request-id (get args "request_id") :session-key (get args "session_key")}
          goal (submit! (get args "caller_crew") (assoc plan :op :create) host)]
      {:result (:id goal)})))

(defn goal-tool [_]
  {:description "Record a goal you take on as a crew member across turns, with or without a requester or account. No promise, scheduling, spending or authority is created. Returns the goal ID."
   :log-arguments? false
   :context #{:caller-crew :session-key :request-id}
   :parameters {:type "object" :additionalProperties false :properties plan-fields
                :required (vec (keys plan-fields))}
   :handler (fn [args]
              (try (create-from-turn! args)
                   (catch Exception _
                     {:isError true :error "Unable to confirm goal. Check the plan, turn and storage."})))})
