(ns isaac.agenda.policy-spec
  (:require [isaac.agenda.policy :as policy]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [describe it should=]]))

(describe "Per-crew operator policy"
  (it "reads the current loaded configuration with no cross-crew or cross-model fallback"
    (let [mem (fs/mem-fs)
          grant {:enabled true :scope "lamp" :effects #{:model :read} :approval #{:read} :limit 2000}
          observer {:enabled true :provider "local" :daily 4000 :input 1900 :output 100}
          agenda {:daily 5000 :grants {"beacon" grant} :observers {"small" observer}}
          install! (fn [options]
                     (fs/spit mem "/ship/config/isaac.edn"
                              (pr-str {:defaults {:frequencies {:crew :engineer}}
                                       :crew {:engineer {:agenda options} :lookout {}}}))
                     (let [{:keys [config errors warnings]} (loader/load-config-result {:root "/ship" :fs mem})]
                       (should= [] errors)
                       (should= [] (filter #(re-find #"agenda" (str (:key %))) warnings))
                       (loader/set-snapshot! config "synthetic operator reload")))]
      (nexus/-with-nexus {:root "/ship" :fs mem}
        (fs/mkdirs mem "/ship/config")
        (install! agenda)
        (should= {:daily 5000 :grants {"beacon" grant}} (policy/limits "engineer"))
        (should= observer (policy/observer "engineer" "small"))
        (should= nil (policy/observer "lookout" "small"))
        (should= nil (policy/observer "engineer" "other"))
        (should= {} (policy/limits "lookout"))
        (install! {})
        (should= {} (policy/limits "engineer"))
        (should= nil (policy/observer "engineer" "small"))))))
