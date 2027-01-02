(ns isaac.agenda.receipt-spec
  (:require
    [clojure.edn :as edn]
    [isaac.agenda.capture-fixture :as fixture]
    [isaac.agenda.cli]
    [isaac.agent.tool.registry :as registry]
    [isaac.agent.turn.store :as turns]
    [isaac.foundation.cli.api :as cli]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [around describe it should should= should-not should-not-contain]]))

(defn- record! [] (fixture/call! fixture/request fixture/host))

(defn- inspect! [status & args]
  (binding [*err* (java.io.StringWriter.)]
    (let [out (with-out-str
                (should= status (cli/run :agenda {:root "/ship" :_raw-args (into ["receipts" "--edn"] args)})))]
      (should-not-contain "chandlery" (str *err*))
      (should-not-contain "cordelia" (str *err*))
      (when (pos? status) (should= "" out))
      (when (zero? status) (edn/read-string out)))))

(describe "Host receipts"
  (around [it]
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (fixture/install! (fs/instance) "/ship")
      (it)))

  (it "returns only the stored ID to the provider and a stable, minimal receipt to the host"
    (let [{:keys [result] :as response} (record!)
          receipt {:status :saved :id result :turn "tide-1"}]
      (should (parse-uuid result))
      (should= result (registry/present-result response))
      (should= receipt (:isaac.agenda/receipt response))
      (should= receipt (:isaac.agenda/receipt (record!)))
      (should= [receipt] (inspect! 0 "engineer" "tide-1"))))

  (it "prints no receipts if the saved beneficiary or session disagrees with the turn"
    (record!)
    (let [store (turns/file-store (fs/instance) "/ship")]
      (doseq [attrs [{:for {:kind :contact :id "someone-else"}}
                     {:for (:for fixture/turn) :session "other"}]]
        (turns/update-turn! store "tide-1" attrs)
        (inspect! 1 "engineer" "tide-1"))))

  (it "rejects a changed state on retry"
    (let [id (:result (record!))
          path (str "/ship/agenda/engineer/commitments/" id ".edn")
          filesystem (fs/instance)]
      (fs/spit filesystem path (pr-str (assoc (edn/read-string (fs/slurp filesystem path)) :state :withdrawn)))
      (let [retry (record!)]
        (should (:isError retry))
        (should-not (:isaac.agenda/receipt retry)))
      (should= [] (inspect! 0 "engineer" "tide-1"))))

  (it "does not accept a receipt supplied by the model"
    (let [response (fixture/call! (assoc fixture/request :isaac.agenda/receipt {:status :saved}) fixture/host)]
      (should (:isError response))
      (should-not (:isaac.agenda/receipt response))
      (should= [] (inspect! 0 "engineer" "tide-1"))))

  (it "requires a crew and a safe turn identifier"
    (doseq [args [[] ["engineer"] ["../other" "tide"] ["engineer" "../tide"] ["engineer" "tide" "more"]]]
      (apply inspect! 1 args))))
