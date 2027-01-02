(ns isaac.agenda.exec-timeouts
  "Project a recent registry warning into two non-content fields. Never parse log text as EDN."
  (:require [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs])
  (:import (java.time Instant)))

(def scope "exec-timeouts")
(def ^:private max-bytes (* 2 1024 1024))

;; Require the full registry record and both line boundaries. Logs can contain arbitrary user text.
(def ^:private warning
  #"(?<=\n)\{:ts \"([0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\.[0-9]{1,9})?Z)\", :level :warn, :event :tool/timed-out, :tool \"exec__run\", :timeout-ms ([1-9][0-9]{0,11}), :file \"isaac/agent/tool/registry\.clj\", :line [0-9]{1,7}\}\r?\n")

(defn- newest [text now]
  (let [since (.minusSeconds now 86400)]
    (reduce
      (fn [best [_ stamp ms]]
        (let [at (try (Instant/parse stamp) (catch Exception _ nil))]
          (if (and at (.isAfter at (or (:at best) since)) (not (.isAfter at now)))
            {:at at :timeout-ms (Long/parseLong ms)}
            best)))
      nil (re-seq warning text))))

(defn scan! [cursor now]
  (let [disk (fs/instance)
        path (str (loader/root) "/logs/server.log")
        size (fs/size disk path)
        modified (fs/modified disk path)
        [previous changed-at] @cursor
        ;; Include an unfinished record across reads. A truncated or rotated log starts a new scan.
        start (if (and previous (> size previous)) (- previous 512) 0)
        offset (max 0 start (- size max-bytes))]
    (when (or (not= previous size) (not= changed-at modified))
      (reset! cursor nil)
      (when-let [data (fs/read-bytes disk path offset (- size offset))]
        (let [text (String. ^bytes data "UTF-8")
              result (newest (if (zero? offset) (str "\n" text) text) now)]
          ;; Rescan the bounded tail if admission was denied or the daily window elapsed.
          (when-not result
            (reset! cursor [(+ offset (alength ^bytes data)) modified]))
          result)))))

(defn assess [ms previous]
  (let [n (inc (count previous))]
    {:category :timeout :occurrences n :done? true
     :finding (str "A host exec__run call reached its " ms " ms limit. "
                   "Check whether the process finished and whether the operation took effect before retrying."
                   (when (> n 1) (str " Recent timeout assessments including this one total " n ".")))}))
