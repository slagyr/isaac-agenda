(ns isaac.agenda.manage
  "On-demand access to standalone crew goals, with optional named Lido restrictions."
  (:require [clojure.string :as str]
            [isaac.agenda.goal :as goal]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.journal :as j :refer [require!]]
            [isaac.agenda.policy :as policy]
            [isaac.agenda.review-reply :as reply]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]))

(defn- owner-turn? [{:keys [store crew principal]} id session active?]
  ;; Lido records named token authentication as :http. The session can supply
  ;; the crew at dispatch, leaving the optional turn :crew absent.
  (when (and (string? id) (string? session) (str/starts-with? session "lido-"))
    (let [turn (turns/read-turn store (j/segment! id))]
      (and (= id (:id turn)) (= session (:session turn))
           (or (nil? (:crew turn)) (= crew (:crew turn)))
           (or (not active?) (= :running (:state turn)))
           (= {:kind :lido} (:origin turn))
           (= {:kind :http :id principal} (:from turn))
           (nil? (:for turn)) (nil? (:parent turn))))))

(defn- access! [crew host]
  (let [{:keys [lido-owner crew-goals]} (policy/goal-access crew)
        disk (fs/instance)
        root (loader/root)]
    ;; An existing named restriction always takes precedence over a broader grant.
    (if (some? lido-owner)
      (let [context {:crew crew :principal (keyword (j/segment! lido-owner))
                     :store (turns/file-store disk root)}]
        (require! (owner-turn? context (:request-id host) (:session-key host) true))
        context)
      (do
        (require! (true? crew-goals))
        {:crew crew :turn (goals/check-turn! disk root crew host)}))))

(defn- visible? [context work]
  (let [{:keys [turn session]} (first (:history work))]
    (and (goals/standalone? (:crew context) work)
         (or (nil? (:principal context)) (owner-turn? context turn session false)))))

(defn- summary [work]
  (select-keys work [:id :revision :state :outcome :wake :review-at]))

(defn- view [work]
  (merge (summary work) (select-keys work [:next-action :done-when :evidence])
         {:remaining (goal/remaining work)
          :decision (some #(get-in % [:command :decision]) (reverse (:history work)))}))

(defn- page [context works {:keys [offset closed] :or {offset 0 closed false} :as args}]
  (require! (and (every? #{:op :offset :closed} (keys args)) (nat-int? offset) (boolean? closed)))
  (let [states (if closed #{:verified :cancelled} #{:open :paused})
        items (->> works (filter #(states (:state %))) (filter #(visible? context %))
                   (drop offset) (take 11) vec)]
    (cond-> {:goals (mapv summary (take 10 items))}
      (> (count items) 10) (assoc :next-offset (+ offset 10)))))

(def ^:private plan-fields #{:outcome :done-when :next-action :wake :review-at})

(defn- command [{:keys [op revision] :as args} work]
  (require! (and (pos-int? revision) (= revision (:revision work))))
  (let [extra (dissoc args :id :op :revision)
        fields (set (keys extra))]
    (require!
      (case op
        "revise" (let [updates (dissoc extra :decision)]
                   (and (contains? extra :decision) (seq updates)
                        (every? plan-fields (keys updates))
                        (not= updates (select-keys work (keys updates)))))
        ("pause" "resume" "cancel") (= #{:decision} fields)
        "evidence" (= #{:criterion :finding} fields)
        "verify" (empty? extra)
        false))
    (cond-> (assoc args :op (keyword op))
      (= "evidence" op) (assoc :uses []))))

(defn- handle! [args]
  (let [crew (j/segment! (get args "caller_crew"))
        host {:request-id (get args "request_id") :session-key (get args "session_key")}
        fields (dissoc args "caller_crew" "request_id" "session_key")
        {:keys [op id] :as params} (update-keys fields keyword)]
    (require! (= (count fields) (count params)))
    (turns/with-turn-lock (loader/root)
      (fn []
        (let [context (access! crew host)
              works (goals/list-goals crew)]
          (case op
            "list" (page context works params)
            "review"
            (do
              (require! (and (= #{:op} (set (keys params))) (:turn context)
                             (true? (:goal-awareness (policy/goal-access crew)))))
              (let [plans (filter #(and (= :open (:state %)) (visible? context %)) works)
                    work (reply/linked-plan crew (:turn context) plans)]
                (require! work)
                (view work)))
            (let [work (some #(when (= id (:id %)) %) works)]
              (require! (and work (visible? context work)))
              (if (= "show" op)
                (do (require! (= #{:op :id} (set (keys params)))) (view work))
                (do (require! (reply/change-allowed? crew (:turn context) work))
                    (view (goals/submit! crew (command params work) host)))))))))))

(defn tool [_]
  (let [text {:type "string" :minLength 1 :maxLength 4096}]
    {:description (str "Manage your own standalone crew goals across conversations. list returns active goals, closed=true selects closed ones. "
                       "review with no arguments inspects the reminder linked to this turn. "
                       "show by id for criteria and progress. Changes require id and current revision. "
                       "revise changed plan fields with decision. pause, resume or cancel with decision. "
                       "evidence requires an exact criterion and finding. verify only after all checks pass.")
     :context #{:caller-crew :session-key :request-id}
     :log-arguments? false
     :parameters {:type "object" :additionalProperties false :required ["op"]
                  :properties {"op" {:type "string" :enum ["list" "review" "show" "revise" "pause" "resume" "cancel" "evidence" "verify"]}
                               "id" text "revision" {:type "integer" :minimum 1}
                               "offset" {:type "integer" :minimum 0} "closed" {:type "boolean"}
                               "outcome" text "done-when" {:type "array" :minItems 1 :items text}
                               "next-action" text "wake" text "review-at" text "decision" text
                               "criterion" text "finding" text}}
     :handler (fn [args]
                (try {:result (pr-str (handle! args))}
                     (catch Exception _
                       {:isError true :error "Unable to confirm goal. Check access, command and revision."})))}))
