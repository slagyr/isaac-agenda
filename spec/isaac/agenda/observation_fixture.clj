(ns isaac.agenda.observation-fixture
  (:require [isaac.agenda.capture-fixture :as f]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.fs :as fs]))

(def contact {:kind :contact :id "cordelia" :authenticated true :comm :gchat :handle "users/one"})
(defn setup! [input reply]
  (f/install! (fs/instance) "/ship")
  (turns/submit! (turns/file-store (fs/instance) "/ship")
                 {:id "today" :session "tower" :state :running :input input :from contact
                  :origin {:kind :gchat :space "spaces/one" :dm? true :user "users/one"}})
  {:caller-crew "engineer" :session-key "tower" :request-id "today" :model "small"
   :reply reply :zone "America/Phoenix" :now "2030-05-14T16:00:00Z"})

(def settings {:enabled true :provider "local" :daily 4096 :input 1800 :output 200})
(def host {:settings (constantly settings) :permitted? (constantly true)
           :estimate (constantly 1000)
           :check! (fn [_] {:issues [:missing] :input 950 :output 10})})
