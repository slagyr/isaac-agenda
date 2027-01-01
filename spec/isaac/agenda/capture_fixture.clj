(ns isaac.agenda.capture-fixture
  (:require
    [isaac.agenda.capture :as capture]
    [isaac.agent.tool.registry :as registry]
    [isaac.agent.turn.store :as turns]))

(def turn {:id "tide-1" :session "bridge" :from {:kind :crew :id "lookout"}
           :for {:kind :contact :id "cordelia" :authenticated true :name "Captain"}
           :input "Unrelated private conversation"})
(def host {:caller-crew "engineer" :request-id "tide-1" :session-key "bridge"})
(def request {"what" "Call the chandlery" "when" "2030-05-14T16:00:00Z"})

(defn call! [args context]
  (registry/execute "agenda__record" args #{"agenda__record"} nil nil {:host-context context}))

(defn install! [filesystem root]
  (turns/submit! (turns/file-store filesystem root) turn)
  (registry/register! (assoc (capture/record-tool {}) :name "agenda__record")))
