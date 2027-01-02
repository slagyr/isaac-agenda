(ns isaac.agenda.cli-spec
  (:require
    [clojure.edn :as edn]
    [clojure.java.io :as io]
    [isaac.agenda.cli]
    [isaac.agent.tool.registry :as registry]
    [isaac.foundation.config.loader :as loader]
    [isaac.foundation.cli.api :as cli]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.module.protocol :as module]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [describe it should should= should-contain]]))

(describe "the Agenda module"
  (it "separates capture, goal creation, handoff access and operator inspection"
    (let [manifest (edn/read-string (slurp (io/resource "isaac-manifest.edn")))
          tool (get-in manifest [:isaac.agent/tools :agenda/record :factory])]
      (should= :isaac.agenda (:id manifest))
      (should (module/module? ((requiring-resolve (:factory manifest)))))
      (should= #{:agenda/record :agenda/goal :agenda/handoff :agenda/manage :agenda/reminder} (set (keys (:isaac.agent/tools manifest))))
      (should= #{"what" "when"} (set (get-in ((requiring-resolve tool) {}) [:parameters :required])))
      (should (get-in manifest [:isaac/cli :agenda :local-only]))))

  (it "applies a single local EDN command and lists the saved goal under the selected root"
    (nexus/-with-nexus {:root "/other" :fs (fs/mem-fs)}
      (let [run (fn [cmd] (cli/run :agenda {:root "/ship" :_raw-args [cmd "engineer" "--edn"]}))
            command {:op :create :outcome "Private repair" :done-when ["Checked"]
                     :next-action "Inspect" :wake "At dawn" :review-at "2030-05-14T16:00:00Z"}
            input (pr-str command)
            out (with-in-str input (with-out-str (should= 0 (run "goal"))))]
        (should= "Private repair" (:outcome (edn/read-string out)))
        (should (fs/exists? (fs/instance) "/ship/agenda/engineer/goals"))
        (binding [*err* (java.io.StringWriter.)]
          (doseq [invalid ["" (str input " {}") "{:op :invalid}" "[]"]]
            (with-in-str invalid (should= 1 (run "goal")))))
        (should= [(edn/read-string out)] (edn/read-string (with-out-str (should= 0 (run "goals"))))))))

  (it "is discovered with Agent when the module is on the classpath"
    (let [filesystem (fs/mem-fs)]
      (nexus/-with-nexus {:root "/ship" :fs filesystem}
        (fs/spit filesystem "/ship/config/isaac.edn"
                 (pr-str {:defaults {:frequencies {:crew :engineer}}
                          :crew {"engineer" {:tools {:allow [:agenda/record]}}}}))
        (let [{:keys [config errors]} (loader/load-config-result {:root "/ship" :fs filesystem})
              index (:module-index config)]
          (should= [] errors)
          (should (contains? index :isaac.agenda))
          (should (some? (get-in index [:isaac.agenda :manifest :isaac.agent/tools :agenda/record])))
          (registry/ensure-policy-tools! index [:agenda/record :agenda/goal])
          (should (some? (registry/lookup "agenda__goal")))
          (should (some? (registry/lookup "agenda__record")))))))

  (it "requires one explicit crew and rejects invalid paths without disclosing records"
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (binding [*err* (java.io.StringWriter.)]
        (doseq [args [[] ["list"] ["list" "../other"] ["list" "one" "two"] ["record" "one"]]]
          (should= 1 (cli/run :agenda {:root "/ship" :_raw-args args})))
        (should-contain "agenda list" (str *err*))))))
