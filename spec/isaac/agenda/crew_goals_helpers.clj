(ns isaac.agenda.crew-goals-helpers
  (:require [gherclj.core :as g]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [should should=]]))

(defn setup! [] (g/assoc! :disk (fs/mem-fs)))

(defn- fresh [run]
  (nexus/-with-nexus {:root "/ship" :fs (g/get :disk)}
    (f/crew-mode!)
    (run)))

(defn start! []
  (fresh
    (fn []
      (let [host (f/unidentified! "first")
            id (f/create! host f/plan)]
        (should (parse-uuid id))
        (g/assoc! :id id)
        (turns/update-turn! (f/store) "first" {:state :finished})))))

(defn- lookup! [host]
  (let [entries (:goals (f/call! host {:op "list"}))]
    (should= [(g/get :id)] (mapv :id entries))
    (f/call! host {:op "show" :id (:id (first entries))})))

(defn inspect! []
  (fresh #(g/assoc! :shown (lookup! (f/open! "bridge" :captain)))))

(defn waiting! []
  (let [work (g/get :shown)]
    (should= (:done-when f/plan) (:remaining work))
    (should= (:wake f/plan) (:wake work))
    (should= 1 (:revision work))))

(defn reschedule! []
  (fresh
    #(f/call! (f/open! "pier" :mate) {:op "revise" :id (g/get :id) :revision 1
                                       :decision "Change review day" :review-at "2030-05-15T16:00:00Z"})))

(defn same-plan! []
  (fresh
    (fn []
      (let [plan (lookup! (f/unidentified! "second"))]
        (should= 2 (:revision plan))
        (should= "2030-05-15T16:00:00Z" (:review-at plan))
        (should= plan (lookup! (f/open! "harbor" :pilot)))
        (should= 1 (count (goals/list-goals "engineer")))))))

(defn lookout! []
  (fresh
    (fn []
      (let [host (assoc (f/open! "pier" :captain) :caller-crew "lookout")
            id (g/get :id)]
        (should= [] (:goals (f/call! host {:op "list"})))
        (g/assoc! :attempts (mapv #(f/raw host %)
                                  [{:op "show" :id id} {:op "show" :id "missing"}
                                   {:op "cancel" :id id :revision 1 :decision "Stop"}]))))))

(defn protected! []
  (let [attempts (g/get :attempts)]
    (should (apply = attempts))
    (should (every? :isError attempts)))
  (fresh
    (fn []
      (let [work (first (goals/list-goals "engineer"))]
        (should= :open (:state work))
        (should= 1 (count (:history work)))))))
