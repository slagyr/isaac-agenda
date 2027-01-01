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
  (it "exposes a write-only tool and local operator inspection"
    (let [manifest (edn/read-string (slurp (io/resource "isaac-manifest.edn")))
          tool (get-in manifest [:isaac.agent/tools :agenda/record :factory])]
      (should= :isaac.agenda (:id manifest))
      (should (module/module? ((requiring-resolve (:factory manifest)))))
      (should= [:agenda/record] (keys (:isaac.agent/tools manifest)))
      (should= #{"what" "when"} (set (get-in ((requiring-resolve tool) {}) [:parameters :required])))
      (should (get-in manifest [:isaac/cli :agenda :local-only]))))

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
          (registry/ensure-policy-tools! index [:agenda/record])
          (should (some? (registry/lookup "agenda__record")))))))

  (it "requires one explicit crew and rejects invalid paths without disclosing records"
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (binding [*err* (java.io.StringWriter.)]
        (doseq [args [[] ["list"] ["list" "../other"] ["list" "one" "two"] ["record" "one"]]]
          (should= 1 (cli/run :agenda {:root "/ship" :_raw-args args})))
        (should-contain "agenda list" (str *err*))))))
