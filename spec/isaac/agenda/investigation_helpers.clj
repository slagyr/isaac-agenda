(ns isaac.agenda.investigation-helpers
  (:require [gherclj.core :as g]
            [isaac.agenda.investigation-fixture :as f]
            [isaac.agenda.journal :as j]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [should should= should-contain]]))

(defn- reopen! [run]
  (nexus/-with-nexus {:root "/ship" :fs (g/get :disk)}
    (f/configure! (g/get :interest) (g/get :policy))
    (f/register! (g/get :calls))
    (run)))

(defn setup! []
  (g/assoc! :calls (atom []))
  (g/assoc! :disk (fs/mem-fs))
  (nexus/-with-nexus {:root "/ship" :fs (g/get :disk)}
    (g/assoc! :interest (f/setup!))))

(defn denied! [] (reopen! #(should (f/denied? "preview"))))
(defn nothing! []
  (reopen! #(do (should= [] (f/results))
                (should= nil (get (j/state "engineer") [:day "2030-05-14"]))))
  (should= [] @(g/get :calls)))

(defn local! [] (g/assoc! :policy f/grant))
(defn bounded! [] (g/assoc! :policy f/model))

(defn duplicate! []
  (reopen! #(do (should= :queued (f/report! "build-1"))
                (should= :duplicate (f/report! "build-1")))))

(defn two! []
  (reopen! #(do (f/report! "build-1") (f/report! "build-2"))))

(defn pause! [] (reopen! #(f/pause! (g/get :interest))))

(defn checks! []
  (dotimes [_ 2] (reopen! f/tick!))
  (reopen! (fn []
             (g/assoc! :rows (f/results))
             (g/assoc! :journal (j/state "engineer")))))

(defn finding! []
  (let [[row :as rows] (g/get :rows)]
    (should= 1 (count rows))
    (should= [:review :storage 0] (mapv row [:state :category :spent]))
    (should-contain "Check free space" (first (:findings row)))))

(defn no-repair! []
  (should= [] @(g/get :calls))
  (doseq [[[type request]] (g/get :journal) :when (= :effect type)]
    (should= :read (:effect request))))

(defn blocked! []
  (let [[first-row second-row] (g/get :rows)]
    (should= :review (:state first-row))
    (should= [:blocked :budget 0] (mapv second-row [:state :reason :spent]))
    (should= 1 (count (:findings second-row)))
    (should-contain "Check free space" (first (:findings second-row)))))

(defn charged! []
  (should= 1 (count @(g/get :calls)))
  (should= 1000 (:spent (first (g/get :rows))))
  (should= 1000 (get (g/get :journal) [:day "2030-05-14"])))

(defn stopped! []
  (let [row (first (g/get :rows))]
    (should= [:blocked :denied [] nil] (mapv row [:state :reason :findings :goal]))))
