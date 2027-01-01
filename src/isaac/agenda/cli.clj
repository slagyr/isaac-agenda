(ns isaac.agenda.cli
  (:require
    [isaac.agenda.capture :as capture]
    [isaac.foundation.cli.api :as cli]
    [isaac.foundation.config.root :as root]
    [isaac.foundation.fs :as fs]))

(def ^:private usage "Usage: isaac agenda list <crew> | isaac agenda receipts <crew> <turn>")

(defmethod cli/run :agenda [_ {:keys [_raw-args] :as opts}]
  (let [[command crew turn] _raw-args
        read-agenda (case [command (count _raw-args)]
                      ["list" 2] #(capture/open-promises (fs/instance) (root/default-root opts) crew)
                      ["receipts" 3] #(capture/receipts (fs/instance) (root/default-root opts) crew turn)
                      nil)]
    (cond
      (#{"--help" "-h"} command) (do (println usage) 0)
      read-agenda
      (try
        (prn (read-agenda))
        0
        (catch Exception _
          (binding [*out* *err*] (println "Cannot read this crew's agenda." usage))
          1))
      :else (do (binding [*out* *err*] (println usage)) 1))))
