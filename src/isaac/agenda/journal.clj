(ns isaac.agenda.journal
  "Private append-only changes. A single event can commit several entity updates."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]))

(defn segment! [s]
  (when-not (and (string? s) (re-matches #"[A-Za-z0-9][-A-Za-z0-9_.]{0,127}" s))
    (throw (ex-info "Invalid Agenda identifier" {})))
  s)

(defn publish! [filesystem path record]
  (let [temp (str path "." (random-uuid) ".tmp")]
    (fs/mkdirs filesystem (fs/parent path))
    (try
      (fs/spit filesystem temp (pr-str record))
      (fs/move filesystem temp path)
      (finally
        (when (fs/exists? filesystem temp) (fs/delete filesystem temp))))))

(defn require! [ok]
  (when-not ok (throw (ex-info "Invalid or unauthorized Agenda operation" {}))))

(defn- directory [root crew]
  (require! (not (str/blank? root)))
  (str root "/agenda/" (segment! crew) "/journal"))

(defn events [filesystem root crew]
  (let [dir (directory root crew)
        size (count (filter #(str/ends-with? % ".edn") (fs/children filesystem dir)))]
    (mapv (fn [n]
            (let [event (edn/read-string (fs/slurp filesystem (str dir "/" n ".edn")))]
              (require! (and (= crew (:owner event)) (= n (:number event)) (map? (:changes event))))
              event))
          (range 1 (inc size)))))

(defn snapshot [entries] (reduce #(merge %1 (:changes %2)) {} entries))

(defn state [crew]
  (let [root (loader/root)]
    (turns/with-turn-lock root #(snapshot (events (fs/instance) root crew)))))

(defn change!
  "f returns [changes result]. Callbacks must never start another transaction."
  [crew f]
  (let [root (loader/root) filesystem (fs/instance) dir (directory root crew)]
    (turns/with-turn-lock root
      (fn []
        (let [entries (events filesystem root crew)
              [changes result] (f (snapshot entries))
              n (inc (count entries))
              path (str dir "/" n ".edn")
              event {:owner crew :number n :changes changes}]
          (when (seq changes)
            (require! (and (map? changes) (= event (edn/read-string (pr-str event)))
                           (not (fs/exists? filesystem path))))
            (publish! filesystem path event)
            (require! (= event (edn/read-string (fs/slurp filesystem path)))))
          result)))))
