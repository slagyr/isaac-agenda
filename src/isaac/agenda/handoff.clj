(ns isaac.agenda.handoff
  "Owner-authorized work across direct turns. No model-supplied principal, route or evidence."
  (:require [clojure.string :as str]
            [isaac.agenda.capture :as capture]
            [isaac.agenda.commitments :as commitments]
            [isaac.agenda.goal :as goal]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.journal :as j :refer [require!]]
            [isaac.agenda.policy :as policy]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]))

(defn- owner-route! [crew id session active?]
  (let [store (turns/file-store (fs/instance) (loader/root))
        turn (turns/read-turn store (j/segment! id))
        party (capture/direct-contact turn)]
    (require! (and party (= id (:id turn)) (= crew (:crew turn))
                   (= (:id party) (policy/owner-contact crew))
                   (string? session) (not (str/blank? session)) (= session (:session turn))
                   (or (not active?) (= :running (:state turn)))))
    {:contact (:id party) :handle (get-in turn [:from :handle]) :space (get-in turn [:origin :space])}))

(defn source!
  "Recheck the original turn, commitment and destination against the current operator policy."
  [{:keys [owner handoff history]}]
  (let [{:keys [commitment route]} handoff
        {:keys [turn session]} (first history)]
    (require! (and handoff (= route (owner-route! owner turn session false))))
    (let [entry (commitments/find! owner commitment)]
      (require! (and (= turn (:turn entry)) (= session (:session entry))
                     (= (:contact route) (get-in entry [:recipient :id]))))
      entry)))

(defn lookup! [crew id]
  (let [goal (some #(when (= id (:id %)) %) (goals/list-goals crew))]
    (require! (:handoff goal))
    (source! goal)
    goal))

(defn- summary [goal]
  (assoc (select-keys goal [:id :revision :state :outcome]) :promise (:state (source! goal))))

(defn- view [{:keys [owner id history state] :as work}]
  (let [remaining (goal/remaining work)
        check (first remaining)
        claim (when check (get (j/state owner) [:check id check]))
        pending? (and claim (goal/current? work claim))
        summary (summary work)]
    (cond-> (merge summary (select-keys work [:inputs :done-when :evidence :wake :review-at :report])
                   {:remaining remaining
                    :decision (some #(get-in % [:command :decision]) (reverse history))})
      pending? (assoc :in-flight check)
      (and check (not pending?) (= :open state (:promise summary)))
      (assoc :next-action (if (empty? (:evidence work)) (:next-action work) check)))))

(defn- normalize [m convert]
  (require! (map? m))
  (let [result (update-keys m convert)]
    (require! (and (= (count m) (count result)) (not (contains? result nil))))
    result))

(defn- start! [crew {:keys [commitment inputs checks next-action review-at]} host route]
  (let [entry (commitments/find! crew commitment)
        inputs (normalize inputs #(if (simple-keyword? %) (name %) %))
        checks (mapv #(normalize % keyword) checks)]
    (require! (and (= :open (:state entry)) (= 1 (:revision entry))
                   (= (:request-id host) (:turn entry)) (= (:session-key host) (:session entry))
                   (= (:contact route) (get-in entry [:recipient :id]))
                   (every? #(= #{:criterion :uses} (set (keys %))) checks)))
    (goals/submit! crew {:op :create :outcome (:what entry) :inputs inputs
                         :done-when (mapv :criterion checks) :wake (:when entry)
                         :next-action next-action :review-at review-at
                         :handoff {:commitment commitment :route route
                                   :uses (into {} (map (juxt :criterion :uses)) checks)}}
                   host)))

(def ^:private commands
  (let [edit #{:op :id :revision :decision}]
    {"start" #{:op :commitment :inputs :checks :next-action :review-at}
     "list" #{:op}
     "show" #{:op :id}
     "correct" (conj edit :input :value)
     "pause" edit "resume" edit "cancel" edit}))

(defn- update! [crew {:keys [id op input value] :as args} host]
  (let [goal (lookup! crew id)
        cmd (select-keys args [:id :revision :decision])]
    (if (= "correct" op)
      (do
        (require! (and (contains? (:inputs goal) input) (not= value (get (:inputs goal) input))))
        (goals/submit! crew (assoc cmd :op :revise :inputs (assoc (:inputs goal) input value)) host))
      (goals/submit! crew (assoc cmd :op (keyword op)) host))))

(defn- handle! [args]
  (let [crew (j/segment! (get args "caller_crew"))
        host {:request-id (get args "request_id") :session-key (get args "session_key")}
        fields (normalize (dissoc args "caller_crew" "request_id" "session_key") keyword)
        {:keys [op id]} fields]
    (require! (= (get commands op) (set (keys fields))))
    (turns/with-turn-lock (loader/root)
      (fn []
        (let [route (owner-route! crew (:request-id host) (:session-key host) true)]
          (case op
            "start" (view (start! crew fields host route))
            "list" (->> (goals/list-goals crew)
                        (filter #(= (:contact route) (get-in % [:handoff :route :contact])))
                        (mapv summary))
            "show" (view (lookup! crew id))
            (view (update! crew fields host))))))))

(defn- execute! [args]
  (let [result (handle! args)]
    (when (and (map? result) (not= "show" (or (:op args) (get args "op"))))
      (when-let [notify! (nexus/get :isaac.agenda/on-change)]
        ;; Notification is a hint after commit. A cold host can rediscover open work.
        (try (notify! (assoc (select-keys result [:id :revision :state]) :crew (get args "caller_crew")))
             (catch Exception _ nil))))
    {:result (pr-str result)}))

(defn tool [_]
  (let [text {:type "string" :minLength 1 :maxLength 4096}]
    {:description (str "Owner-only report handoffs in private chat. start needs this turn's record receipt as commitment, "
                       "named inputs, ordered checks with the input names each uses, next-action and review-at (ISO instant). "
                       "list to locate work, show by id. correct one input and value, pause, resume or cancel by id, "
                       "current revision and explicit decision. Cancellation leaves the promise unresolved. No execution or sending.")
     :context #{:caller-crew :session-key :request-id}
     :log-arguments? false
     :parameters {:type "object" :additionalProperties false :required ["op"]
                  :properties {"op" {:type "string" :enum (vec (sort (keys commands)))}
                               "commitment" text "id" text "revision" {:type "integer" :minimum 1}
                               "inputs" {:type "object" :additionalProperties text}
                               "checks" {:type "array" :minItems 1
                                         :items {:type "object" :additionalProperties false
                                                 :required ["criterion" "uses"]
                                                 :properties {"criterion" text
                                                              "uses" {:type "array" :items text :minItems 1}}}}
                               "next-action" text "review-at" text "decision" text "input" text "value" text}}
     :handler (fn [args]
                (try (execute! args)
                     (catch Exception _
                       {:isError true :error "Cannot confirm this handoff. Check access, request and revision."})))}))
