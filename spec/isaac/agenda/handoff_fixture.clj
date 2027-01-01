(ns isaac.agenda.handoff-fixture
  (:require [clojure.edn :as edn]
            [isaac.agent.tool.registry :as registry]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [should=]]))

(def owner {:kind :contact :id "cordelia" :authenticated true :name "Captain" :comm :gchat :handle "users/1"})
(def bridge {:caller-crew "engineer" :request-id "watch" :session-key "bridge"})
(def dock (assoc bridge :request-id "arrival" :session-key "dock"))
(def forged (assoc bridge :request-id "guest" :session-key "pier"))
(def at "2030-05-14T16:00:00Z")
(def plan {:op "start" :inputs {"lot" "stores-A" "passengers" "8"}
           :checks [{:criterion "Stock" :uses ["lot"]}
                    {:criterion "Shortage" :uses ["lot" "passengers"]}]
           :next-action "Count meals" :review-at at})

(defn store [] (turns/file-store (fs/instance) (loader/root)))

(defn turn! [{:keys [request-id session-key]} from space]
  (turns/submit! (store) {:id request-id :session session-key :crew "engineer"
                          :state :running :from from :for from
                          :origin {:kind :gchat :dm? true :space space :user (:handle from)}}))

(defn install! [contact]
  (let [filesystem (fs/instance) root (loader/root)
        file (str root "/config/isaac.edn")]
    (fs/mkdirs filesystem (fs/parent file))
    (fs/spit filesystem file
             (pr-str {:defaults {:frequencies {:crew :engineer}}
                      :crew {:engineer {:agenda (if contact {:owner-contact contact} {})
                                        :tools {:allow [:agenda/record :agenda/handoff :agenda/goal]}}}}))
    (let [{:keys [config errors]} (loader/load-config-result {:root root :fs filesystem})]
      (should= [] errors)
      (loader/set-snapshot! config "Synthetic handoff")
      (doseq [entry (get-in config [:module-index :isaac.agenda :manifest :isaac.agent/tools])]
        (registry/register-tool-entry! entry)))))

(defn execute [ctx tool command]
  (registry/execute tool command #{"agenda__record" "agenda__handoff" "agenda__goal"}
                    nil nil {:host-context ctx}))

(defn raw [ctx command] (execute ctx "agenda__handoff" command))
(defn call! [ctx command]
  (let [result (raw ctx command)]
    (when (:isError result) (throw (ex-info "Handoff rejected" result)))
    (edn/read-string (:result result))))

(defn record! []
  (:result (execute bridge "agenda__record" {:what "Save the departure report and tell me the shortage"
                                             :when "Once the stock is checked"})))

(defn start! []
  (turn! bridge owner "spaces/bridge")
  (call! bridge (assoc plan :commitment (record!))))

(defn correct [id]
  {:op "correct" :id id :revision 1 :input "passengers" :value "7" :decision "One passenger cancelled"})

(defn move! []
  (turns/update-turn! (store) "watch" {:state :finished})
  (turn! dock owner "spaces/dock"))
