(ns isaac.agenda.capture
  "Write-only promise capture. A saved recipient is provenance, never delivery authority."
  (:require
    [c3kit.apron.schema :as schema]
    [clojure.edn :as edn]
    [clojure.string :as str]
    [isaac.agent.turn.store :as turns]
    [isaac.foundation.config.loader :as loader]
    [isaac.foundation.fs :as fs])
  (:import (java.time Instant)
           (java.util UUID)))

(defn- segment! [s]
  (when-not (and (string? s) (re-matches #"[A-Za-z0-9][-A-Za-z0-9_.]{0,127}" s))
    (throw (ex-info "Invalid Agenda identifier" {})))
  s)

(defn- directory [root crew]
  (str root "/agenda/" (segment! crew) "/commitments"))

(defn- read-entry [filesystem path crew]
  (let [record (edn/read-string (fs/slurp filesystem path))]
    (when-not (and (= crew (:owner record))
                   (= (fs/filename path) (str (:id record) ".edn")))
      (throw (ex-info "Agenda entry does not match its location" {})))
    record))

(defn open-promises [filesystem root crew]
  (let [dir (directory root crew)]
    (->> (fs/children filesystem dir)
         (filter #(str/ends-with? % ".edn"))
         (map #(read-entry filesystem (str dir "/" %) crew))
         (filter #(= :open (:state %)))
         (sort-by (juxt :created-at :id))
         vec)))

(defn- publish! [filesystem path record]
  (let [temp (str path "." (random-uuid) ".tmp")]
    (fs/mkdirs filesystem (fs/parent path))
    (try
      (fs/spit filesystem temp (pr-str record))
      (fs/move filesystem temp path)
      (finally
        (when (fs/exists? filesystem temp) (fs/delete filesystem temp))))))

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

(defn receipts [filesystem root crew turn-id]
  (segment! turn-id)
  (turns/with-turn-lock root
    (fn []
      (let [turn (turns/read-turn (turns/file-store filesystem root) turn-id)
            entries (filter #(= turn-id (:turn %)) (open-promises filesystem root crew))]
        (mapv (fn [entry]
                (when-not (and (matching-turn? entry turn)
                               (= (:id entry) (entry-id entry))
                               (inputs (select-keys entry [:what :when])))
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
