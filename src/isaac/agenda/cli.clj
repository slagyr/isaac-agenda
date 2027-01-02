(ns isaac.agenda.cli
  (:require
    [clojure.edn :as edn]
    [isaac.agenda.capture :as capture]
    [isaac.agenda.commitments :as commitments]
    [isaac.agenda.goals :as goals]
    [isaac.agenda.investigations :as investigations]
    [isaac.agenda.reviews :as reviews]
    [isaac.agenda.reminder-events :as events]
    [isaac.foundation.cli.api :as cli]
    [isaac.foundation.config.root :as root]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]))

(def ^:private usage
  "Usage: isaac agenda list <crew> | interest <crew> | failure <crew> <scope> <run> | investigations <crew> | signal <crew> <job-run-id> | receipts <crew> <turn> | history <crew> <id> | close <crew> < command.edn | goals <crew> | reviews <crew> | goal <crew> < command.edn")

(defn- read-command []
  (let [reader (java.io.PushbackReader. *in*)
        eof (Object.)
        command (edn/read reader)]
    (when-not (and (map? command) (identical? eof (edn/read {:eof eof} reader)))
      (throw (ex-info "Expected one command" {})))
    command))

(defmethod cli/run :agenda [_ {:keys [_raw-args] :as opts}]
  (let [[command crew turn run-id] _raw-args
        run (case [command (count _raw-args)]
              ["list" 2] #(capture/open-promises (fs/instance) (root/default-root opts) crew)
              ["receipts" 3] #(capture/receipts (fs/instance) (root/default-root opts) crew turn)
              ["signal" 3] #(events/signal! crew turn)
              ["interest" 2] #(investigations/interest! crew (read-command))
              ["failure" 4] #(investigations/report! crew turn run-id *in*)
              ["investigations" 2] #(investigations/results crew)
              ["history" 3] #(commitments/history crew turn)
              ["close" 2] #(commitments/edit! crew (read-command) {:now (str (java.time.Instant/now))})
              ["reviews" 2] #(reviews/outstanding crew)
              ["goals" 2] #(goals/list-goals crew)
              ["goal" 2] #(goals/submit! crew (read-command))
              nil)]
    (cond
      (#{"--help" "-h"} command) (do (println usage) 0)
      run
      (try
        (nexus/-with-nested-nexus {:root (root/default-root opts)}
          (prn (run)))
        0
        (catch Exception _
          (binding [*out* *err*] (println "Cannot confirm Agenda operation. Check the command, revision and storage."))
          1))
      :else (do (binding [*out* *err*] (println usage)) 1))))
