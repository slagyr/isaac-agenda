(ns isaac.agenda.event-helpers
  (:require [gherclj.core :as g]
            [isaac.agenda.commitments :as c]
            [isaac.agenda.event-fixture :as e]
            [isaac.agenda.outbound-fixture :as d]
            [isaac.agenda.reminder-fixture :as t]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [should should=]]))

(defn ready! []
  (g/assoc! :disk (fs/mem-fs))
  (g/assoc! :messages (atom [])))

(defn- reopen! [f]
  (t/reopen (g/get :disk) (g/get :messages) #(do (e/install!) (f))))

(defn- watch! [args]
  (let [item (t/call! (t/host) args)]
    (g/assoc! :id (:id item))
    (should= :open (:state item))))

(defn job! [] (reopen! #(watch! e/job)))

(defn quiet! []
  (reopen! #(t/tick! t/noon))
  (should= [] @(g/get :messages)))

(defn finish! []
  (dotimes [_ 2] (reopen! #(should= 0 (e/signal! "launch-42"))))
  (should= [] @(g/get :messages)))

(defn check! [] (dotimes [_ 2] (reopen! #(t/tick! t/one))))

(defn- state! [expected]
  (reopen! #(should= expected (:state (c/find! "engineer" (g/get :id))))))

(defn- received! [text]
  (should= [{:imessage/target d/phone :content (str "Reminder: " text)}]
           (mapv #(select-keys (:record %) [:imessage/target :content]) @(g/get :messages)))
  (state! :kept))

(defn launched! [] (received! "Check the launch result"))
(defn inspected! [] (received! "Inspection verified"))

(defn cancel! []
  (reopen! (fn []
             (let [host (t/host) [item] (:reminders (t/call! host {:op "list"}))]
               (should= (g/get :id) (:id item))
               (t/call! host (assoc (select-keys item [:id :revision]) :op "cancel"))))))

(defn withdrawn! []
  (state! :withdrawn)
  (should= [] @(g/get :messages)))

(defn unknown! []
  (reopen! #(should (:isError (t/raw (t/host) (assoc e/job :match "missing"))))))

(defn declined! []
  (reopen! #(should= [] (:reminders (t/call! (t/host) {:op "list"}))))
  (quiet!))

(defn goal! []
  (reopen! (fn []
             (let [id (e/goal!)]
               (g/assoc! :goal id)
               (watch! (e/watch id))))))

(defn evidence! [] (reopen! #(e/evidence! (g/get :goal) 1)))
(defn verify! [] (reopen! #(e/verify! (g/get :goal) 1)))
