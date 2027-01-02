(ns isaac.agenda.cli
  (:require
    [clojure.edn :as edn]
    [clojure.tools.cli :as options]
    [isaac.agenda.cli-output :as output]
    [isaac.agenda.disk-work :as disk]
    [isaac.foundation.cli.common :as common]
    [isaac.agenda.capture :as capture]
    [isaac.agenda.commitments :as commitments]
    [isaac.agenda.goals :as goals]
    [isaac.agenda.investigations :as investigations]
    [isaac.agenda.investigation-review :as review]
    [isaac.agenda.reviews :as reviews]
    [isaac.agenda.journal :as journal]
    [isaac.agenda.reminder-events :as events]
    [isaac.foundation.cli.api :as cli]
    [isaac.foundation.config.root :as root]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]))

(defmethod cli/option-spec :agenda [_]
  [[nil "--edn" "Print one EDN value"]
   [nil "--json" "Print one JSON value"]
   [nil "--pending" "List only investigations awaiting a decision"]
   ["-h" "--help" "Show this help"]])

(defmethod cli/help :agenda [_]
  (str "Usage: isaac agenda <command> <crew> [arguments] [--edn | --json]\n\n"
       "  list <crew>                              Open commitments\n"
       "  receipts <crew> <turn>                   Saved commitment IDs\n"
       "  history <crew> <id>                      Commitment revisions\n"
       "  close <crew> < command.edn               Close a commitment\n"
       "  goals <crew>                             Goals and verification checks\n"
       "  goal <crew> < command.edn                Create or change a goal\n"
       "  reviews <crew>                           Due reviews\n"
       "  interest <crew> < command.edn            Create, pause or resume an interest\n"
       "  failure <crew> <scope> <run> < log.txt   Report a failure\n"
       "  investigations <crew> [--pending]        Findings and suggested checks\n"
       "  review <crew> <number> acknowledge | dismiss\n"
       "  review <crew> <number> promote < plan.edn\n"
       "  cleanup <crew> <number> approve|decline <proposal-id>\n"
       "  signal <crew> <job-run-id>               Record a completed job\n\n"
       "Output defaults to plain text. Use --edn or --json for scripts. Input stays unchanged.\n"
       "Example: isaac agenda list engineer --json"))

(defn- read-command []
  (let [reader (java.io.PushbackReader. *in*)
        eof (Object.)
        command (edn/read reader)]
    (when-not (and (map? command) (identical? eof (edn/read {:eof eof} reader)))
      (throw (ex-info "Expected one command" {})))
    command))

(defmethod cli/run :agenda [_ {:keys [_raw-args] :as opts}]
  (let [{:keys [options arguments errors]} (options/parse-opts _raw-args (cli/option-spec :agenda) :strict true)
        [command crew turn run-id proposal] arguments
        run (case [command (count arguments)]
              ["list" 2] #(capture/open-promises (fs/instance) (root/default-root opts) crew)
              ["receipts" 3] #(capture/receipts (fs/instance) (root/default-root opts) crew turn)
              ["signal" 3] #(events/signal! crew turn)
              ["interest" 2] #(investigations/interest! crew (read-command))
              ["failure" 4] #(investigations/report! crew turn run-id *in*)
              ["investigations" 2] #(cond->> (investigations/results crew)
                                      (:pending options) (filterv (fn [row] (#{:review :approval} (:state row)))))
              ["cleanup" 5] #(let [row (disk/decide! crew turn run-id proposal)]
                                (investigations/result (journal/state crew) row))
              ["review" 4] #(review/review! crew turn run-id (when (= "promote" run-id) (read-command)))
              ["history" 3] #(commitments/history crew turn)
              ["close" 2] #(commitments/edit! crew (read-command) {:now (str (java.time.Instant/now))})
              ["reviews" 2] #(reviews/outstanding crew)
              ["goals" 2] #(goals/list-goals crew)
              ["goal" 2] #(goals/submit! crew (read-command))
              nil)]
    (cond
      (and (:pending options) (not= "investigations" command))
      (do (binding [*out* *err*] (println "--pending applies only to investigations.")) 1)
      (and (:edn options) (:json options))
      (do (binding [*out* *err*] (println "Choose either --edn or --json.")) 1)
      (seq errors) (do (binding [*out* *err*] (doseq [error errors] (println error))) 1)
      (:help options) (do (println (cli/help :agenda)) 0)
      run
      (try
        (nexus/-with-nested-nexus {:root (root/default-root opts)}
          (let [result (run)]
            (cond
              (:edn options) (prn result)
              (:json options) (common/print-json! result)
              :else (println (output/human arguments result options)))))
        0
        (catch Exception _
          (binding [*out* *err*]
            (println (case command
                       "cleanup" "Check the pending proposal, approval deadline and current grant."
                       "review"
                       "Cannot confirm review. Check the number and decision. Promotion requires the same valid plan and an active grant."
                       "Cannot confirm Agenda operation. Check the command, revision and storage.")))
          1))
      :else (do (binding [*out* *err*] (println (cli/help :agenda))) 1))))
