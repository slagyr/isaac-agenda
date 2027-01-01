(ns isaac.agenda.awareness-helpers
  (:require [gherclj.core :as g]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agent.drive.request :as request]
            [isaac.agent.drive.tools-config :as tools]
            [isaac.agent.llm.api.grover :as grover]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [should= should-contain should-not-contain]]))

(defn- fresh [run]
  (f/fresh (g/get :disk)
    (fn [] (f/configure! {:crew-goals true :goal-awareness true}) (run))))

(defn waiting! []
  (g/assoc! :disk (fs/mem-fs))
  (fresh
    (fn []
      (let [host (f/open! "bridge" :captain)]
        (f/create! host (assoc f/plan :outcome "Review the lifeboat inventory"))
        (f/create! host (assoc f/plan :outcome "Inspect the beacon"))
        (turns/update-turn! (f/store) "bridge" {:state :finished})
        (g/assoc! :before (goals/list-goals "engineer"))))))

(defn- ask! [input offered?]
  (fresh
    (fn []
      (let [host (f/unidentified! "fresh")
            _ (turns/update-turn! (f/store) "fresh" {:input input :origin {:kind :cli}})
            cfg (loader/snapshot "Trial request")
            index (:module-index cfg)
            provider (grover/make "grover" {})
            entry {:type "message" :message {:role "user" :content input}}
            opts {:crew "engineer" :session-name (:session-key host) :request-id "fresh" :model "test"
                  :module-index index :transcript [entry]
                  :tools (tools/active-tools provider (if offered? #{"agenda__manage"} #{}) index)}
            render #(request/build-chat-request provider %)]
        (g/assoc! :baseline (render (dissoc opts :request-id)))
        (g/assoc! :request (render opts))
        (should= input (get-in entry [:message :content]))
        (should= input (:input (turns/read-turn (f/store) "fresh")))))))

(defn relevant! [] (ask! "How many lifeboats should the ship have?" true))
(defn unrelated! [] (ask! "What is a good night for stargazing?" true))
(defn denied! [] (ask! "Tell me about lifeboats." false))

(defn included! []
  (let [message (last (:messages (g/get :request)))]
    (should= "user" (:role message))
    (should-contain "Review the lifeboat inventory" (pr-str message))
    (should-contain (:wake f/plan) (pr-str message))
    (should-not-contain "Inspect the beacon" (pr-str message))))

(defn unchanged! []
  (should= (first (:messages (g/get :baseline))) (first (:messages (g/get :request))))
  (fresh #(should= (g/get :before) (goals/list-goals "engineer"))))

(defn absent! [] (should= (g/get :baseline) (g/get :request)))
