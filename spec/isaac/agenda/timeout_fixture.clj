(ns isaac.agenda.timeout-fixture
  (:require [isaac.agenda.investigation-fixture :as f]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [should=]]))

(def log-path "/ship/logs/server.log")
(def grant (assoc f/grant :scope "exec-timeouts" :limit 1))

(defn install! [id policy]
  (let [disk (fs/instance)
        data {:defaults {:frequencies {:crew :engineer}}
              :crew {:engineer {:agenda {:daily 1 :grants {id policy}}}}
              :agenda {:investigations {:engineer {:enabled true :exec-timeouts id}}}}]
    (fs/spit disk "/ship/config/isaac.edn" (pr-str data))
    (let [{:keys [config errors]} (loader/load-config-result {:root "/ship" :fs disk})]
      (should= [] errors)
      (loader/set-snapshot! config "Timeout source test"))))

(defn line [stamp ms]
  (str (pr-str (array-map :ts (str stamp) :level :warn :event :tool/timed-out
                          :tool "exec__run" :timeout-ms ms
                          :file "isaac/agent/tool/registry.clj" :line 451)) "\n"))

(def recent (line (.minusSeconds f/at 9000) 95000))
(def private-line "{:event :tool/start, :tool \"exec__run\", :arguments \"sensitive\"}\n")

(defn log! [text]
  (fs/mkdirs (fs/instance) "/ship/logs")
  (fs/spit (fs/instance) log-path text))
