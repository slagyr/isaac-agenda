(ns isaac.agenda.investigation-fixture
  (:require [clojure.edn :as edn]
            [isaac.agenda.cli]
            [isaac.agenda.review-service :as service]
            [isaac.foundation.cli.api :as cli]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.foundation.reconfigurable :as life]
            [isaac.foundation.scheduler.runtime :as scheduler]
            [speclj.core :refer [should=]])
  (:import (java.time Instant)))

(def at (Instant/parse "2030-05-14T16:00:00Z"))
(def excerpt "Build log from the runner\nERROR: No space left on device")
(def grant {:enabled true :scope "preview" :effects #{:read} :approval #{} :limit 1000})
(def model (assoc grant :effects #{:read :model} :analyzer "local"))
(def limits {:input 600 :cached 200 :output 200})

(defn raw [args input]
  (let [code (atom nil)
        out (binding [*err* (java.io.StringWriter.)]
              (with-in-str input
                (with-out-str (reset! code (cli/run :agenda {:root "/ship" :_raw-args args})))))]
    [@code out]))

(defn command [args input]
  (let [[code text] (raw (conj args "--edn") input)]
    (should= 0 code)
    (edn/read-string text)))

(defn interest! [fields] (command ["interest" "engineer"] (pr-str fields)))
(defn results [] (command ["investigations" "engineer"] ""))
(defn report! [run] (command ["failure" "engineer" "preview" run] excerpt))
(defn denied? [scope] (= 1 (first (raw ["failure" "engineer" scope "run-1"] excerpt))))
(defn pause! [id] (interest! {:op :pause :id id :revision 1}))

(defn configure! [id policy]
  (let [disk (fs/instance)
        base {:defaults {:frequencies {:crew :engineer}} :crew {:engineer {}}}
        data (if policy
               (-> base
                   (assoc-in [:crew :engineer :agenda] {:daily 1000 :grants {id policy}})
                   (assoc :agenda {:investigations {:engineer {:enabled true :sources {"preview" id}}}}))
               base)]
    (fs/mkdirs disk "/ship/config")
    (fs/spit disk "/ship/config/isaac.edn" (pr-str data))
    (let [{:keys [config errors]} (loader/load-config-result {:root "/ship" :fs disk})]
      (should= [] errors)
      (loader/set-snapshot! config "Test investigations"))))

(defn register! [calls]
  (nexus/register! [:isaac.agenda/analyzers "local"]
                   {:limits limits
                    :invoke! (fn [data bounds]
                               (swap! calls conj [data bounds])
                               {:input 300 :cached 0 :output 20 :finding "Check available disk capacity."})}))

(defn setup! []
  (configure! nil nil)
  (:id (interest! {:op :create :subject "Preview jobs" :party "operator"})))

(defn fresh [run]
  (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
    (let [calls (atom []) id (setup!)]
      (register! calls)
      (run id calls))))

(defn tick! []
  (let [runtime (scheduler/create {:clock (constantly at)})
        instance (service/make {})
        slice (:agenda (loader/snapshot "Test scheduler"))]
    (nexus/register! [:scheduler] runtime)
    (try
      (life/on-load instance slice)
      (let [[task] (scheduler/list-tasks runtime)]
        (should= :interval (get-in task [:trigger :kind]))
        ((:handler task) {:now at}))
      (finally
        (life/on-unload instance slice)
        (scheduler/shutdown! runtime)))))
