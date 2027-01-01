(ns isaac.agenda.observation-steps
  (:require [gherclj.core :as g :refer [defgiven defwhen defthen helper!]]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.agenda.observation :as o]
            [isaac.agenda.observation-fixture :as f]
            [isaac.agenda.capture :as capture]
            [isaac.agenda.capture-fixture :as fixture]
            [speclj.core :refer [should=]]))

(helper! isaac.agenda.observation-steps)

(defn records [] (capture/open-promises (fs/instance) "/ship" "engineer"))

(defn step0 []
  (g/assoc! :filesystem (fs/mem-fs))
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (let [ctx (f/setup! "Call and report" "I'll call and report tomorrow")]
      (g/assoc! :ctx ctx)
      (let [answer (fixture/call! fixture/request (select-keys ctx (keys fixture/host)))]
        (should= :saved (get-in answer [:isaac.agenda/receipt :status])))
      (should= 1 (count (records)))
      (g/assoc! :records (records)))))

(defgiven "a reply promises two actions but saves only one" isaac.agenda.observation-steps/step0)

(defn step1 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (g/assoc! :report (o/observe! (g/get :ctx) f/host))))

(defwhen "the authorized observer compares the reply with the saved record" isaac.agenda.observation-steps/step1)

(defn step2 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (should= [:missing] (:issues (g/get :report)))
    (should= (g/get :records) (records))))

(defthen "it reports the missing action without changing the record" isaac.agenda.observation-steps/step2)

(defn step3 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (should= 2000 (:reserved (g/get :report)))
    (should= nil (o/observe! (g/get :ctx) f/host))))

(defthen "the extra call counts against the observation limit" isaac.agenda.observation-steps/step3)
