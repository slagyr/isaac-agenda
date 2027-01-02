(ns isaac.agenda.investigation-review-helpers
  (:require [gherclj.core :as g]
            [isaac.agenda.budget :as budget]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.investigation-fixture :as f]
            [isaac.agenda.investigation-review-fixture :as r]
            [isaac.agenda.journal :as j]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [should= should-contain should-not-contain]]))

(defn- reopen! [run]
  (nexus/-with-nexus {:root "/ship" :fs (g/get :disk)}
    (f/register! (g/get :calls))
    (f/configure! (g/get :interest) f/grant)
    (run)))

(defn ready! []
  (g/assoc! :disk (fs/mem-fs))
  (g/assoc! :calls (atom []))
  (nexus/-with-nexus {:root "/ship" :fs (g/get :disk)}
    (g/assoc! :interest (f/setup!)))
  (reopen! #(do (r/ready! (g/get :interest))
                (g/assoc! :finding (first (f/results))))))

(defn acknowledge! [] (reopen! #(r/decide! "acknowledge")))

(defn- saved! [state]
  (reopen! (fn []
             (let [[row] (f/results)]
               (should= state (:state row))
               (should= (:findings (g/get :finding)) (:findings row))
               (should= [] (f/command r/pending ""))))))

(defn acknowledged! [] (saved! :acknowledged))

(defn refused! []
  (reopen! #(should= [1 ""] (f/raw (r/args "dismiss") ""))))

(defn- twice! [action]
  (let [first-result (reopen! #(r/decide! action))]
    (should= first-result (reopen! #(r/decide! action)))))

(defn dismiss! [] (twice! "dismiss"))
(defn dismissed! [] (saved! :dismissed))
(defn promote! [] (twice! "promote"))

(defn shared! []
  (reopen! (fn []
             (let [[assessment child :as all] (goals/list-goals "engineer")
                   row (first (f/results))]
               (should= [:verified :open] (mapv :state all))
               (should= (:follow-up row) (:id child))
               (should= [(:id assessment)] (:needs child))
               (should= (:id assessment) (budget/account-id (j/state "engineer") (:id child)))))))

(defn idle! []
  (reopen! #(do (f/tick!)
                (should= 0 (:spent (first (f/results))))
                (should= [] @(g/get :calls)))))

(defn conversations! []
  (doseq [id ["first" "second"]]
    (reopen! #(do (r/enable! {:cli true})
                  (g/assoc! (keyword id) (r/local! id))))))

(defn once! []
  (should-contain "investigation" (g/get :first))
  (should-not-contain "preview" (g/get :first))
  (should= nil (g/get :second)))

(defn quiet! []
  (should= nil (g/get :first))
  (should= nil (g/get :second)))
