(ns isaac.agenda.reminders
  "One-time direct reminders. Commit the promise and its wake in one transaction."
  (:require [clojure.string :as str]
            [isaac.agenda.capture :as capture]
            [isaac.agenda.commitments :as c]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.journal :as j :refer [require!]]
            [isaac.agenda.outbound :as outbound]
            [isaac.agenda.reminder-events :as events]
            [isaac.agenda.reviews :as reviews]
            [isaac.agenda.wakes :as wakes]
            [isaac.agent.comm.protocol :as comm]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs])
  (:import (java.time Instant OffsetDateTime)))

(defn- route [crew] (outbound/direct-route crew :reminder-delivery))

(defn- recipient [id record]
  {:kind :direct :id (outbound/route-id id record)})

(defn- belongs? [record entry]
  (and record (= (:recipient entry) (recipient (:id entry) record))))

(defn- open-for [state record]
  (->> (capture/reminders state)
       (map #(capture/effective state %))
       (filter #(and (= :open (:state %)) (belongs? record %)))
       (sort-by #(some-> (:trigger-at %) Instant/parse))))

(defn- summary [state entry]
  (cond-> (select-keys entry [:id :what :trigger-at :useful-until :revision :state])
    (:event entry) (merge (select-keys entry [:event :match :when :goal-revision]))
    (capture/uncertain? state (:id entry)) (assoc :delivery :unknown)))

(defn- instant [s] (str (.toInstant (OffsetDateTime/parse s))))

(defn- dates [now args prior]
  (let [at (instant (:at args))
        until (if (contains? args :useful-until) (instant (:useful-until args)) prior)]
    (require! (and (not (c/reached? now at)) (not (c/reached? at until))))
    (cond-> {:when at :trigger-at at :due-at at}
      until (assoc :useful-until until))))

(defn- wake [entry]
  (let [base (select-keys entry [:id :revision])]
    (if-let [event (:event entry)]
      (assoc base :source (keyword event) :match (:match entry))
      (assoc base :source :clock :at (:trigger-at entry) :review-at (:trigger-at entry)))))

(defn- condition [state {:keys [now] :as context} args]
  (if (= "watch" (:op args))
    (let [event (events/condition state context args)]
      (if (contains? args :useful-until)
        (let [until (instant (:useful-until args))]
          (require! (not (c/reached? now until)))
          (assoc event :useful-until until))
        event))
    (do
      (require! (= #{:op :what :at} (set (keys (dissoc args :useful-until)))))
      (dates now args nil))))

(defn- schedule [state {:keys [crew turn record now] :as context} {:keys [what] :as args}]
  (require! (and (string? what) (not (str/blank? what)) (<= (count what) 512)
                 (not (re-find #"[\p{Cc}\p{Zl}\p{Zp}]" what))))
  (let [fields (assoc (condition state context args) :what (str/trim what) :turn (:id turn) :session (:session turn))
        identity-fields [:turn :session :what :trigger-at :event :match :goal-revision]
        prior (some #(when (= (select-keys fields identity-fields) (select-keys % identity-fields)) %)
                    (capture/reminders state))]
    (if prior
      (do (require! (and (belongs? record prior) (= (:useful-until fields) (:useful-until prior))))
          [nil (summary state (capture/effective state prior))])
      (let [id (str (random-uuid))
            entry (assoc fields :id id :state :open :revision 1 :owner crew
                                :recipient (recipient id record) :created-at now)]
        [{[:reminder id] entry [:wake id] (wake entry)} (summary state entry)]))))

(defn- change [state {:keys [now turn record]} {:keys [id revision op] :as args}]
  (let [base (state [:reminder id])
        entry (capture/effective state base)
        keys* (set (keys args))
        required #{:op :id :revision}]
    (require! (and base (belongs? record entry) (pos-int? revision)
                   (not (capture/uncertain? state id)) (not (c/reached? now (:useful-until entry)))))
    (let [cmd (case op
                "cancel" (do (require! (= required keys*)) {:op :withdrawn})
                "reschedule" (do (require! (nil? (:event entry)))
                                 (require! (= (conj required :at) (disj keys* :useful-until)))
                                 (assoc (dates now args (:useful-until entry)) :op :revise)))
          update (c/transition entry (assoc cmd :id id :revision revision)
                               {:now now :turn (:id turn) :agreement (:recipient entry)})
          result (merge entry update)]
      [(cond-> {[:promise id] update}
         (= :revise (:op cmd)) (assoc [:wake id] (wake result)))
       (summary state result)])))

(defn- handle! [input]
  (let [crew (j/segment! (get input "caller_crew"))
        host {:request-id (get input "request_id") :session-key (get input "session_key")}
        params (dissoc input "caller_crew" "request_id" "session_key")
        args (update-keys params keyword)]
    (require! (= (count args) (count params)))
    (j/change! crew
      (fn [state]
        (let [turn (goals/check-turn! (fs/instance) (loader/root) crew host)
              {:keys [record settings]} (route crew)
              context {:settings settings :turn turn :crew crew :record record :now (str (Instant/now reviews/*clock*))}]
          (require! (events/requester? turn record))
          (case (:op args)
            "list" (do (require! (= #{:op} (set (keys args))))
                       [nil {:reminders (mapv #(summary state %) (open-for state record))}])
            "events" (do (require! (= #{:op} (set (keys args))))
                         [nil {:events (events/available state context)}])
            ("schedule" "watch") (schedule state context args)
            (change state context args)))))))

(defn tool [_]
  (let [text {:type "string" :minLength 1 :maxLength 512}]
    {:description (str "One-time reminder to the current direct requester only. schedule requires what and at "
                       "(ISO timestamp with UTC offset), optional useful-until. For events first call events. "
                       "watch requires what, event, match and the listed revision for a goal. "
                       "list open reminders first for "
                       "reschedule (new at, optional useful-until) or cancel, both require id and revision.")
     :log-arguments? false :context #{:caller-crew :session-key :request-id}
     :parameters {:type "object" :additionalProperties false :required ["op"]
                  :properties {"op" {:type "string" :enum ["schedule" "events" "watch" "list" "reschedule" "cancel"]}
                               "event" {:type "string" :enum ["job-finished" "goal-verified"]} "match" text
                               "what" text "at" text "useful-until" text "id" text
                               "revision" {:type "integer" :minimum 1}}}
     :handler (fn [args]
                (try {:result (pr-str (handle! args))}
                     (catch Exception _
                       {:isError true :error "Cannot confirm reminder. Check the direct route, available events, time with offset, expiry and revision."})))}))

(defn check! [crew clock]
  (when-let [{:keys [channel record] :as expected} (route crew)]
    (let [state (j/state crew)
          now #(str (clock))
          candidate? (events/candidates crew state (:settings expected) (now))
          host {:sources #{:clock :job-finished :goal-verified} :now now
                :event-status (partial events/status crew expected)
                :allowed? #(and (belongs? record %) (= expected (route crew)))
                :send! (fn [entry key]
                         (let [message (assoc record :id key :content (str "Reminder: " (:what entry)))]
                           (if (true? (:ok (comm/send! channel message))) :sent :unknown)))}]
      (doseq [{:keys [id] :as entry} (open-for state record)
              :when (and (not (capture/uncertain? state id)) (candidate? entry))]
        (wakes/send! crew id host)))))
