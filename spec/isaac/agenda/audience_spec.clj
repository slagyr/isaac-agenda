(ns isaac.agenda.audience-spec
  (:require
    [isaac.agenda.capture :as capture]
    [isaac.agenda.capture-fixture :as fixture]
    [isaac.agent.turn.store :as turns]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [around describe it should=]]))

(def current {:id "today" :session "tower" :state :running
              :origin {:kind :gchat :space "spaces/one" :dm? true :user "users/one"}
              :from {:kind :contact :id "cordelia" :authenticated true :comm :gchat :handle "users/one"}})
(def host {:caller-crew "engineer" :session-key "tower" :request-id "today"})

(defn- select-for [context]
  (capture/for-turn (fs/instance) "/ship" context))

(describe "Agenda context for a private turn"
  (around [it]
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (fixture/install! (fs/instance) "/ship")
      (turns/submit! (turns/file-store (fs/instance) "/ship") current)
      (fixture/call! fixture/request fixture/host)
      (it)))

  (it "selects only the action and trigger, ignoring model claims of identity"
    (should= [{:what "Call the chandlery" :when "2030-05-14T16:00:00Z"}]
             (select-for (assoc host :recipient "someone-else"))))

  (it "checks the stored origin, contact and current session before reading the crew agenda"
    (let [store (turns/file-store (fs/instance) "/ship")]
      (with-redefs [capture/open-promises (fn [& _] (throw (AssertionError. "unexpected read")))]
        (doseq [ctx [nil {} (assoc host :request-id "../today") (assoc host :session-key "wrong")]]
          (should= [] (select-for ctx)))
        (doseq [change [{:state :finished} {:crew "other"} {:from nil}
                        {:for false}
                        {:for (assoc (:from current) :handle "users/other")}
                        {:origin (dissoc (:origin current) :dm?)}
                        {:origin (assoc (:origin current) :dm? "true")}
                        {:origin (assoc (:origin current) :user "users/other")}
                        {:for {:kind :contact :id "cordelia" :authenticated false}}
                        {:origin (assoc (:origin current) :parent "delegated")}]]
          (turns/update-turn! store "today" (merge current {:for nil :crew nil} change))
          (should= [] (select-for host))))))

  (it "excludes unauthenticated captures and records whose source changed"
    (let [store (turns/file-store (fs/instance) "/ship")]
      (turns/update-turn! store "tide-1" {:for {:kind :contact :id "cordelia" :authenticated false}})
      (fixture/call! (assoc fixture/request "what" "Unverified") fixture/host)
      (should= [] (select-for host)))))
