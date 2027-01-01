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
      (when-not (fs/file? filesystem path)
        (throw (ex-info "Could not publish Agenda record" {})))
      (finally
        (when (fs/exists? filesystem temp) (fs/delete filesystem temp))))))

(defn- save! [filesystem root {:keys [owner turn session what] :as entry}]
  ;; Serialize with turn writes across processes. Only the final .edn is visible to readers.
  (let [key-data (pr-str [owner session turn what (:when entry)])
        id       (str (UUID/nameUUIDFromBytes (.getBytes key-data "UTF-8")))
        path     (str (directory root owner) "/" id ".edn")]
    (turns/with-turn-lock root
      (fn []
        (if (fs/file? filesystem path)
          (let [prior (read-entry filesystem path owner)]
            (when-not (= entry (select-keys prior (keys entry)))
              (throw (ex-info "Conflicting capture" {}))))
          (publish! filesystem path (assoc entry :id id :state :open :created-at (str (Instant/now)))))
        id))))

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

(defn- capture! [args]
  (let [owner (segment! (get args "caller_crew"))
        turn-id (segment! (get args "request_id"))
        session (get args "session_key")
        filesystem (fs/instance)
        root (loader/root)
        turn (when (and (seq root) (string? session) (not (str/blank? session)))
               (turns/read-turn (turns/file-store filesystem root) turn-id))
        recipient (beneficiary turn)
        fields (inputs (dissoc args "caller_crew" "request_id" "session_key"))]
    (cond
      (not (and recipient (= session (:session turn)) (= turn-id (:id turn))))
      {:isError true :error "Agenda requires a matching turn with an identified recipient."}

      (nil? fields)
      {:isError true :error "Supply only a specific action (what) and a time or condition (when)."}

      :else
      {:result (save! filesystem root (assoc fields :owner owner :session session
                                             :turn turn-id :recipient recipient))})))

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
