(ns isaac.agenda.guidance-fixture
  (:require
    [isaac.agent.drive.request :as request]
    [isaac.agent.drive.tools-config :as tools]
    [isaac.foundation.config.loader :as loader]
    [isaac.foundation.fs :as fs]
    [speclj.core :refer [should=]]))

(defn inputs [policy replacement]
  (let [filesystem (fs/instance)]
    (fs/spit filesystem "/ship/config/isaac.edn"
             (pr-str {:defaults {:frequencies {:crew :engineer}
                                 :crew {:tools (select-keys policy [:allow])}}}))
    (fs/spit filesystem "/ship/config/crew/engineer/_.edn" (pr-str {:tools (select-keys policy [:deny])}))
    (when replacement
      (fs/spit filesystem "/ship/config/crew/engineer/system-prompt/agenda-capture.md" replacement))
    (let [{:keys [config errors]} (loader/load-config-result {:root "/ship" :fs filesystem})
          index (:module-index config)
          {:keys [sections allowed-tools]}
          (request/prompt-inputs {:crew "engineer" :crew-members (:crew config)
                                  :session-key "bridge" :config config :module-index index} "/ship" nil)]
      (should= [] errors)
      {:sections sections :tools (tools/active-tools nil allowed-tools index)
       :allowed-tools allowed-tools :module-index index})))
