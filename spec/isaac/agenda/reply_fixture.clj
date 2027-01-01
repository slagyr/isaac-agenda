(ns isaac.agenda.reply-fixture
  (:require [isaac.agenda.awareness :as awareness]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agenda.outbound :as outbound]
            [isaac.agenda.outbound-fixture :as delivery]
            [isaac.agent.comm.protocol :as comm]
            [isaac.agent.turn.store :as turns]))

(def direct {:kind :imessage :chat-guid (str "any;-;" delivery/phone)
             :handle delivery/phone :sent-at (str delivery/at) :message-rowid 123})
(def chat {:kind :gchat :dm? true :space "spaces/BRIDGE" :user "users/42"})
(def sender {:kind :handle :authenticated true :comm :gchat :id "users/42"})

(deftype Chat [])
(extend Chat comm/Comm
  (assoc comm/defaults :send! (fn [_ _] {:ok true :target "spaces/BRIDGE" :marker "[thread:ABCD1234]"})))

(defn send-review! [] (outbound/check! "engineer" (constantly delivery/at)))

(defn reply! [message changes]
  (let [id (str (random-uuid)) session (str "new-" id)]
    (turns/submit! (f/store)
      (merge {:id id :session session :state :running :input message :created-at (str delivery/at)
              :origin direct :from {:kind :submit}} changes))
    {:caller-crew "engineer" :request-id id :session-key session}))

(defn note [host]
  (awareness/note (assoc host :crew (:caller-crew host))))

(defn inspect! [host] (f/call! host {:op "review"}))
(defn denied? [host] (:isError (f/raw host {:op "review"})))
