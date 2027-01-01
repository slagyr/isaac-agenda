(ns isaac.agenda.cli
  (:require
    [isaac.agenda.capture :as capture]
    [isaac.foundation.cli.api :as cli]
    [isaac.foundation.config.root :as root]
    [isaac.foundation.fs :as fs]))

(def ^:private usage "Usage: isaac agenda list <crew>")

(defmethod cli/run :agenda [_ {:keys [_raw-args] :as opts}]
  (let [[command crew] _raw-args]
    (cond
      (#{"--help" "-h"} command) (do (println usage) 0)
      (and (= "list" command) (= 2 (count _raw-args)))
      (try
        (prn (capture/open-promises (fs/instance) (root/default-root opts) crew))
        0
        (catch Exception _
          (binding [*out* *err*] (println "Cannot read this crew's agenda." usage))
          1))
      :else (do (binding [*out* *err*] (println usage)) 1))))
