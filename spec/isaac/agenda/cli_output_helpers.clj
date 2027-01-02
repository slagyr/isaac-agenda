(ns isaac.agenda.cli-output-helpers
  (:require [cheshire.core :as json]
            [clojure.edn :as edn]
            [gherclj.core :as g]
            [isaac.agenda.cli-output-fixture :refer [output plan]]
            [isaac.agenda.investigation-fixture :as f]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [should= should-contain should-not-contain]]))

(defn- fresh! [run]
  (g/assoc! :disk (fs/mem-fs))
  (nexus/-with-nexus {:root "/ship" :fs (g/get :disk)} (run)))

(defn assessed! []
  (fresh! (fn []
            (f/configure! (f/setup!) f/grant)
            (f/report! "build-42")
            (f/tick!))))

(defn inspect! []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :disk)}
    (g/assoc! :report (output ["investigations" "engineer"]))))

(defn plain! []
  (doseq [part ["preview" "build-42" "Check free space" "Review the findings" "0 tokens"]]
    (should-contain part (g/get :report)))
  (should-not-contain ":findings" (g/get :report)))

(defn save! []
  (fresh! #(g/assoc! :saved (json/parse-string (output ["goal" "engineer" "--json"] plan) true))))

(defn formats! []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :disk)}
    (g/assoc! :edn (edn/read-string (output ["goals" "engineer" "--edn"])))
    (g/assoc! :json (json/parse-string (output ["goals" "engineer" "--json"]) true))))

(defn same! []
  (let [saved (g/get :saved)]
    (should= [saved] (g/get :json))
    (should= [[(:id saved) 1 "Check the stores"]]
             (mapv (juxt :id :revision :outcome) (g/get :edn)))))

(defn conflict! []
  (fresh! #(g/assoc! :attempt (f/raw ["goal" "engineer" "--edn" "--json"] plan))))

(defn empty-goals! []
  (should= [1 ""] (g/get :attempt))
  (nexus/-with-nexus {:root "/ship" :fs (g/get :disk)}
    (should-contain "No goals for engineer" (output ["goals" "engineer"]))))
