(ns isaac.agenda.receipt-helpers
  (:require
    [clojure.edn :as edn]
    [gherclj.core :as g]
    [isaac.agenda.capture-helpers :as capture]
    [isaac.agenda.cli]
    [isaac.foundation.cli.api :as cli]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [should should=]]))

(defn corrupt! []
  (let [move fs/move]
    (with-redefs [fs/move (fn [filesystem source destination]
                            (move filesystem source destination)
                            (let [entry (edn/read-string (fs/slurp filesystem destination))]
                              (fs/spit filesystem destination (pr-str (assoc entry :what "Changed action")))))]
      (capture/capture! "Check the stores" "at four"))))

(defn distinct! [n]
  (let [receipts (g/get :receipts)]
    (should= n (count (set receipts)))
    (doseq [{:keys [id] :as receipt} receipts]
      (should (parse-uuid id))
      (should= {:id id :turn "tide" :status :saved} receipt))))

(defn- inspect [crew turn status]
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (binding [*err* (java.io.StringWriter.)]
      (with-out-str
        (should= status (cli/run :agenda {:root "/ship" :_raw-args ["receipts" crew turn "--edn"]}))))))

(defn matches! [crew turn]
  (let [records (edn/read-string (inspect crew turn 0))]
    (should= (frequencies (set (g/get :receipts))) (frequencies records))))

(defn none! [crew turn]
  (should= [] (edn/read-string (inspect crew turn 0))))

(defn fails! [] (should= "" (inspect "engineer" "tide" 1)))
