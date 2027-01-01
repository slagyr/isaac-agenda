(ns isaac.agenda.manage-fixture
  (:require [clojure.edn :as edn]
            [isaac.agent.tool.registry :as registry]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [should=]]))

(def plan {:outcome "Review the lifeboats" :done-when ["Boats counted" "Gaps listed"]
           :next-action "Count the boats" :wake "Wait for the captain to say start"
           :review-at "2030-05-14T16:00:00Z"})

(defn configure! [agenda]
  (let [filesystem (fs/instance) root (loader/root)
        file (str root "/config/isaac.edn")]
    (fs/mkdirs filesystem (fs/parent file))
    (fs/spit filesystem file
             (pr-str {:defaults {:frequencies {:crew :engineer}}
                      :crew (zipmap [:engineer :lookout]
                                    (repeat {:agenda agenda :tools {:allow [:agenda/goal :agenda/manage]}}))}))
    (let [{:keys [config errors]} (loader/load-config-result {:root root :fs filesystem})]
      (should= [] errors)
      (loader/set-snapshot! config "Goal management test")
      (doseq [entry (get-in config [:module-index :isaac.agenda :manifest :isaac.agent/tools])]
        (registry/register-tool-entry! entry)))))

(defn install! [owner] (configure! (if owner {:lido-owner owner} {})))

(defn crew-mode! [] (configure! {:crew-goals true}))

(defn fresh [disk run]
  (nexus/-with-nexus {:root "/ship" :fs disk}
    (install! "captain")
    (run)))

(defn store [] (turns/file-store (fs/instance) (loader/root)))

(defn open! [turn who]
  (let [session (str "lido-" turn)]
    (turns/submit! (store) {:id turn :session session :state :running :origin {:kind :lido}
                            :from {:kind :http :id who} :for nil})
    {:caller-crew "engineer" :request-id turn :session-key session}))

(defn unidentified! [id]
  (turns/submit! (store) {:id id :session "radio" :state :running :origin {:kind :radio} :crew "engineer"})
  {:caller-crew "engineer" :request-id id :session-key "radio"})

(defn execute [host tool args]
  (registry/execute tool args #{"agenda__goal" "agenda__manage"} nil nil {:host-context host}))

(defn create! [host data] (:result (execute host "agenda__goal" data)))
(defn raw [host args] (execute host "agenda__manage" args))

(defn call! [host args]
  (let [response (raw host args)]
    (when (:isError response) (throw (ex-info "Goal command failed" {})))
    (edn/read-string (:result response))))
