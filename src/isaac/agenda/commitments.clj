(ns isaac.agenda.commitments
  (:require [clojure.string :as str]
            [isaac.agenda.capture :as capture]
            [isaac.agenda.journal :as j :refer [require!]]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs])
  (:import (java.time Instant LocalTime ZoneId)))

(defn reached? [now at]
  (and at (not (.isBefore (Instant/parse now) (Instant/parse at)))))

(defn resolve-time [value {:keys [now zone]}]
  (if (string? value)
    (str (Instant/parse value))
    (let [{:keys [days time]} value
          _ (require! (and (= #{:days :time} (set (keys value))) (nat-int? days)))
          z (ZoneId/of zone)
          local (-> (Instant/parse now) (.atZone z) .toLocalDate (.plusDays days) (.atTime (LocalTime/parse time)))
          offsets (.getValidOffsets (.getRules z) local)]
      (require! (= 1 (count offsets)))
      (str (.toInstant local (first offsets))))))

(defn- original [crew state id]
  ;; Timed reminders are published in the same journal event as their clock wake.
  (or (state [:reminder id])
      (let [filesystem (fs/instance) root (loader/root)
            base (some #(when (= id (:id %)) %) (capture/originals filesystem root crew))]
        (require! (and base (capture/verified? (turns/file-store filesystem root) base)))
        base)))

(defn current [crew state id]
  (capture/effective state (original crew state id)))

(defn find! [crew id] (current crew (j/state crew) id))

(def ^:private dates [:trigger-at :due-at :useful-until])
(def ^:private terms (into [:what :when] dates))

(defn- valid-text? [s limit]
  (and (string? s) (not (str/blank? s)) (<= (count s) limit)))

(defn- revise [entry changes host]
  (require! (and (seq changes) (= changes (select-keys changes terms))
                 (= (:agreement host) (:recipient entry))))
  (let [updated (merge entry changes)
        result (reduce (fn [e k] (if-let [v (get e k)] (assoc e k (resolve-time v host)) (dissoc e k)))
                       updated dates)
        times (keep #(some-> (get result %) Instant/parse) dates)]
    (require! (and (valid-text? (:what result) 4096) (valid-text? (:when result) 512)
                   (= (seq times) (seq (sort times)))))
    result))

(defn transition [entry {:keys [id revision op] :as cmd} {:keys [now turn] :as host}]
  (require! (and (= id (:id entry)) (= revision (:revision entry)) (= :open (:state entry))))
  (let [fields (dissoc cmd :id :revision :op)
        revised (case op
                  :revise (revise entry fields host)
                  (:withdrawn :kept :missed :expired)
                  (do (require! (and (empty? fields)
                                     (or (not= :expired op) (reached? now (:useful-until entry)))))
                      (assoc entry :state op)))]
    (-> revised (update :revision inc)
        (assoc :changed-at (str (Instant/parse now)) :changed-turn turn)
        (select-keys (into terms [:revision :state :changed-at :changed-turn])))))

(defn edit!
  "Trusted host only. Agreement is independently attested for this exact change."
  [crew {:keys [id] :as cmd} host]
  (j/change! crew
    (fn [state]
      (let [entry (current crew state id)
            update (transition entry cmd host)]
        (require! (not (and (state [:reminder id]) (= :revise (:op cmd)))))
        (require! (not (capture/uncertain? state id)))
        [{[:promise id] update} (merge (apply dissoc entry dates) update)]))))

(defn history [crew id]
  (let [root (loader/root)]
    (turns/with-turn-lock root
      (fn []
        (into [(assoc (original crew (j/state crew) id) :revision 1)]
              (keep #(get-in % [:changes [:promise id]]))
              (j/events (fs/instance) root crew))))))
