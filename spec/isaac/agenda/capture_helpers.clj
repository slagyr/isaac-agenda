(ns isaac.agenda.capture-helpers
  (:require
    [clojure.edn :as edn]
    [clojure.java.io :as io]
    [gherclj.core :as g]
    [isaac.agent.tool.registry :as registry]
    [isaac.agent.turn.store :as turns]
    [isaac.foundation.cli.registry :as cli]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [should should=]]))

(defn- manifest []
  (edn/read-string (slurp (io/resource "isaac-manifest.edn"))))

(defn serving! [id]
  (let [filesystem (fs/mem-fs)]
    (g/assoc! :filesystem filesystem)
    (turns/submit! (turns/file-store filesystem "/ship")
                   {:id "tide" :session "bridge" :from {:kind :contact :id id}})))

(defn unidentified! []
  (turns/update-turn! (turns/file-store (g/get :filesystem) "/ship") "tide" {:from {:kind :submit}}))

(defn- record! [args]
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (registry/register-tool-entry! (find (:isaac.agent/tools (manifest)) :agenda/record))
    (let [result (registry/execute "agenda__record" args #{"agenda__record"} nil nil
                                   {:host-context {:caller-crew "engineer" :session-key "bridge" :request-id "tide"}})]
      (when-let [receipt (:isaac.agenda/receipt result)]
        (g/assoc! :receipts (conj (g/get :receipts) receipt)))
      (g/assoc! :args args)
      (g/assoc! :result result))))

(defn capture! [what trigger] (record! {"what" what "when" trigger}))
(defn empty-action! [trigger] (capture! "" trigger))
(defn claimed! [who what trigger] (record! {"to" who "what" what "when" trigger}))

(defn retry! []
  (g/assoc! :first-receipt (:result (g/get :result)))
  (record! (g/get :args)))

(defn received! []
  (should (parse-uuid (:result (g/get :result)))))

(defn same! []
  (received!)
  (should= (g/get :first-receipt) (:result (g/get :result))))

(defn refused! [] (should= true (:isError (g/get :result))))

(defn reopen! [crew]
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (cli/register-cli-command! (first (:isaac/cli (manifest))))
    (let [run (:run-fn (cli/get-command "agenda"))
          out (with-out-str (should= 0 (run {:root "/ship" :_raw-args ["list" crew "--edn"]})))]
      (g/assoc! :entries (edn/read-string out)))))

(defn promises! [table]
  (let [actual (for [{:keys [recipient what when state]} (g/get :entries)]
                 (do (should= :open state)
                     [(str (name (:kind recipient)) ":" (:id recipient)) what when]))]
    (should= ["recipient" "what" "when"] (:headers table))
    (should= (frequencies (:rows table)) (frequencies actual))))

(defn none! [] (should= [] (g/get :entries)))
