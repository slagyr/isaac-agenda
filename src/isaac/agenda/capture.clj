(ns isaac.agenda.capture
  "Write-only promise capture. A saved recipient is provenance, never delivery authority."
  (:require
    [c3kit.apron.schema :as schema]
    [clojure.edn :as edn]
    [clojure.string :as str]
    [isaac.agenda.journal :as journal]
    [isaac.agent.turn.store :as turns]
    [isaac.foundation.config.loader :as loader]
    [isaac.foundation.fs :as fs])
  (:import (java.time Instant)
           (java.util UUID)))

(def segment! journal/segment!)
(def publish! journal/publish!)

(defn- directory [root crew]
  (str root "/agenda/" (segment! crew) "/commitments"))

(defn- read-entry [filesystem path crew]
  (let [record (edn/read-string (fs/slurp filesystem path))]
    (when-not (and (= crew (:owner record))
                   (= (fs/filename path) (str (:id record) ".edn")))
      (throw (ex-info "Agenda entry does not match its location" {})))
    record))

(defn originals [filesystem root crew]
  (let [dir (directory root crew)]
    (->> (fs/children filesystem dir)
         (filter #(str/ends-with? % ".edn"))
         (map #(read-entry filesystem (str dir "/" %) crew))
         (filter #(= :open (:state %)))
         (sort-by (juxt :created-at :id))
         vec)))

(defn effective [state original]
  (merge (assoc original :revision 1) (get state [:promise (:id original)])))

(defn reminders [state]
  (keep (fn [[[kind] base]] (when (= :reminder kind) base)) state))

(defn uncertain? [state id]
  (#{:started :unknown} (get-in state [[:delivery id] :state])))

(defn open-promises [filesystem root crew]
  (turns/with-turn-lock root
    (fn []
      (let [state (journal/snapshot (journal/events filesystem root crew))]
        (->> (concat (originals filesystem root crew) (reminders state))
             (map #(cond-> (effective state %)
                     (uncertain? state (:id %)) (assoc :delivery :unknown)))
             (filterv #(= :open (:state %))))))))

(defn- text-field [limit]
  {:type :string :validate #(and (string? %) (not (str/blank? %)) (<= (count %) limit))})

(def ^:private input-schema {:what (text-field 4096) :when (text-field 512)})

(defn- inputs [args]
  (let [fields (update-keys args {"what" :what "when" :when :what :what :when :when})]
    (when (and (= 2 (count args)) (= #{:what :when} (set (keys fields))))
      (try
        (update-vals (schema/validate! input-schema fields) str/trim)
        (catch Exception _ nil)))))

(defn- beneficiary [turn]
  (let [party (or (:for turn) (:from turn))]
    (when (and (#{:contact :crew} (:kind party))
               (string? (:id party)) (not (str/blank? (:id party))))
      (select-keys party [:kind :id :authenticated]))))

(defn- entry-id [{:keys [owner session turn what] :as entry}]
  (let [key-data (pr-str [owner session turn what (:when entry)])]
    (str (UUID/nameUUIDFromBytes (.getBytes key-data "UTF-8")))))

(defn- receipt [{:keys [id turn]}]
  {:status :saved :id id :turn turn})

(defn- matching-turn? [entry turn]
  (and (some? (:recipient entry))
       (= (:turn entry) (:id turn))
       (= (:session entry) (:session turn))
       (= (:recipient entry) (beneficiary turn))))

(defn- present? [s]
  (and (string? s) (not (str/blank? s))))

(defn direct-contact [{:keys [origin from] :as turn}]
  ;; A resolved name or an inherited beneficiary alone does not prove who is listening.
  (when (and (= :gchat (:kind origin)) (true? (:dm? origin))
             (nil? (:parent origin)) (present? (:space origin))
             (= :contact (:kind from)) (true? (:authenticated from))
             (= :gchat (:comm from)) (present? (:handle from))
             (= (:handle from) (:user origin))
             (present? (:id from))
             (or (nil? (:for turn))
                 (let [identity-keys [:kind :id :authenticated :comm :handle]]
                   (= (select-keys from identity-keys) (select-keys (:for turn) identity-keys)))))
    (beneficiary turn)))

(defn verified? [store entry]
  (and (= (:id entry) (entry-id entry))
       (inputs (select-keys entry [:what :when]))
       (matching-turn? entry (turns/read-turn store (segment! (:turn entry))))))

(defn for-turn
  "Host-only selection for one running turn. Pass Agent's trusted context, never tool arguments.
   No automatic disclosure to a session, the model or a delivery channel."
  [filesystem root {:keys [caller-crew session-key request-id]}]
  (try
    (segment! caller-crew)
    (segment! request-id)
    (if (and (present? root) (present? session-key))
      (turns/with-turn-lock root
        (fn []
          (let [store (turns/file-store filesystem root)
                turn (turns/read-turn store request-id)
                party (direct-contact turn)]
            (if (and party (= request-id (:id turn)) (= session-key (:session turn))
                     (= :running (:state turn))
                     (or (nil? (:crew turn)) (= caller-crew (:crew turn))))
              (->> (originals filesystem root caller-crew)
                   (filter #(= party (:recipient %)))
                   (filter #(verified? store %))
                   (map (partial effective (journal/snapshot (journal/events filesystem root caller-crew))))
                   (filter #(= :open (:state %)))
                   (mapv #(select-keys % [:what :when])))
              []))))
      [])
    (catch Exception _ [])))

(defn receipts [filesystem root crew turn-id]
  (segment! turn-id)
  (turns/with-turn-lock root
    (fn []
      (let [store (turns/file-store filesystem root)
            entries (filter #(= turn-id (:turn %)) (originals filesystem root crew))]
        (mapv (fn [entry]
                (when-not (verified? store entry)
                  (throw (ex-info "Cannot verify Agenda receipt" {})))
                (receipt entry))
              entries)))))

(defn- save! [filesystem root entry]
  (let [id (entry-id entry)
        path (str (directory root (:owner entry)) "/" id ".edn")
        expected (assoc entry :id id :state :open)]
    (when-not (fs/file? filesystem path)
      (publish! filesystem path (assoc expected :created-at (str (Instant/now)))))
    ;; Verify the final file on first publication and on every retry.
    (let [saved (read-entry filesystem path (:owner entry))]
      (when-not (= expected (select-keys saved (keys expected)))
        (throw (ex-info "Conflicting capture" {})))
      {:result id :isaac.agenda/receipt (receipt saved)})))

(defn- capture! [args]
  (let [owner (segment! (get args "caller_crew"))
        turn-id (segment! (get args "request_id"))
        session (get args "session_key")
        filesystem (fs/instance)
        root (loader/root)
        fields (inputs (dissoc args "caller_crew" "request_id" "session_key"))]
    (if-not fields
      {:isError true :error "Supply only a specific action (what) and a time or condition (when)."}
      (turns/with-turn-lock root
        (fn []
          (let [turn (when (and (seq root) (string? session) (not (str/blank? session)))
                       (turns/read-turn (turns/file-store filesystem root) turn-id))
                entry (assoc fields :owner owner :session session :turn turn-id :recipient (beneficiary turn))]
            (if (matching-turn? entry turn)
              (save! filesystem root entry)
              {:isError true :error "Agenda requires a matching turn with an identified recipient."})))))))

(defn record-tool [_]
  {:description "Record one accepted promise to the current beneficiary that survives this turn. Supply the concrete action and its time or trigger. Returns a receipt only. This cannot schedule, send or execute work."
   :log-arguments? false
   :context #{:caller-crew :session-key :request-id}
   :parameters {:type "object" :additionalProperties false
                :properties {"what" {:type "string" :minLength 1 :maxLength 4096
                                     :description "The action and its object, e.g. remind you to return the keys."}
                             "when" {:type "string" :minLength 1 :maxLength 512
                                     :description "Agreed time with time zone or event that triggers the promise."}}
                :required ["what" "when"]}
   :handler (fn [args]
              (try (capture! args)
                   (catch Exception _
                     {:isError true :error "Agenda could not confirm capture. Check the turn and storage."})))})
