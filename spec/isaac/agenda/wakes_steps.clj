(ns isaac.agenda.wakes-steps
  (:require [gherclj.core :as g :refer [defgiven defwhen defthen helper!]]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.agenda.capture-fixture :as f]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.wakes :as w]
            [speclj.core :refer [should=]]))

(helper! isaac.agenda.wakes-steps)

(def at "2030-05-14T16:00:00Z")
(def host {:sources #{:beacon} :now (constantly at) :allowed? (constantly true)
           :send! (fn [_ _] (swap! (g/get :calls) inc) (throw (ex-info "Timeout" {})))})
(defn send-report [] (w/send! "engineer" (g/get :report) host))

(defn step0 []
  (g/assoc! :filesystem (fs/mem-fs))
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (f/install! (fs/instance) "/ship")
    (let [id (:result (f/call! (assoc f/request "what" "Report repair") f/host))
          goal (goals/submit! "engineer" {:op :create :outcome "Repair" :done-when ["Lit"]
                                          :next-action "Inspect" :wake "Alert" :review-at at})
          update! #(goals/submit! "engineer" (assoc % :id (:id goal) :revision 1))]
      (g/assoc! :calls (atom 0))
      (g/assoc! :report id)
      (update! {:op :link :commitment id})
      (update! {:op :evidence :criterion "Lit" :finding "Confirmed" :uses []})
      (g/assoc! :verified (update! {:op :verify}))
      (w/register! "engineer" {:id id :revision 1 :source :beacon :match "lit" :review-at at} host))))

(defgiven "a verified repair awaits a report on a registered alert" isaac.agenda.wakes-steps/step0)

(defn step1 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (should= 1 (w/signal! "engineer" :beacon "lit" host))
    (should= 0 (w/signal! "engineer" :beacon "lit" host))
    (should= :unknown (send-report))))

(defwhen "the alert repeats and the sender loses its response" isaac.agenda.wakes-steps/step1)

(defn step2 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (should= :unknown (send-report))
    (should= 1 @(g/get :calls))
    (should= [(g/get :verified)] (goals/list-goals "engineer"))))

(defthen "restart surfaces uncertainty without repeating the repair or send" isaac.agenda.wakes-steps/step2)

(defn step3 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (let [id (g/get :report) attempt (:attempt (w/status "engineer" id host))]
      (w/reconcile! "engineer" id attempt :sent host)
      (should= :kept (send-report))
      (should= [(g/get :verified)] (goals/list-goals "engineer")))))

(defthen "reconciliation closes only the report" isaac.agenda.wakes-steps/step3)
