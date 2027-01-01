(ns isaac.agenda.manage-helpers
  (:require [gherclj.core :as g]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [should should=]]))

(defn- fresh [run] (f/fresh (g/get :disk) run))
(defn- work [id] (some #(when (= id (:id %)) %) (goals/list-goals "engineer")))
(defn- command [op] {:op op :id (g/get :id)})
(defn- manage! [args] (f/call! (g/get :host) args))
(defn- change! [op revision extra] (manage! (merge (command op) {:revision revision} extra)))
(defn- finding! [revision criterion finding]
  (change! "evidence" revision {:criterion criterion :finding finding}))

(defn begin! []
  (g/assoc! :disk (fs/mem-fs))
  (fresh
    (fn []
      (f/install! nil)
      (let [host (f/open! "bridge" :captain)
            id (f/create! host f/plan)]
        (should (parse-uuid id))
        (g/assoc! :id id)
        (g/assoc! :original (work id))
        (turns/update-turn! (f/store) "bridge" {:state :finished})))))

(defn revisit! []
  (fresh #(g/assoc! :host (f/open! "dock" :captain))))

(defn ask! []
  (fresh
    (fn []
      (let [items (:goals (manage! {:op "list"}))]
        (should= [(g/get :id)] (mapv :id items))
        (g/assoc! :shown (manage! {:op "show" :id (:id (first items))}))))))

(defn criteria! []
  (let [shown (g/get :shown)]
    (should= f/plan (select-keys shown (keys f/plan)))
    (should= (:done-when f/plan) (:remaining shown))))

(defn untouched! []
  (fresh #(should= (g/get :original) (work (g/get :id)))))

(defn revise! []
  (fresh
    (fn []
      (finding! 1 "Boats counted" "Two vessels")
      (change! "revise" 1 {:decision "Captain requested a seat count instead"
                           :done-when ["Seats counted" "Gaps listed"]}))))

(defn stale! []
  (fresh
    (fn []
      (should= {} (:evidence (manage! (command "show"))))
      (should (:isError (f/raw (g/get :host) (assoc (command "verify") :revision 2)))))))

(defn verify! []
  (fresh
    (fn []
      (finding! 2 "Seats counted" "Twelve usable seats")
      (finding! 2 "Gaps listed" "No missing seats for ten sailors")
      (should= :verified (:state (change! "verify" 2 {}))))))

(defn closed! []
  (fresh
    (fn []
      (should= [] (:goals (manage! {:op "list"})))
      (should= [(g/get :id)] (mapv :id (:goals (manage! {:op "list" :closed true}))))
      (should= 2 (count (:evidence (manage! (command "show"))))))))

(defn cancel! []
  (fresh
    (fn []
      (g/assoc! :radio (work (f/create! (g/get :host) (assoc f/plan :outcome "Inspect the radio"))))
      (should= :paused (:state (change! "pause" 1 {:decision "Hold"})))
      (should= :open (:state (change! "resume" 2 {:decision "Continue"})))
      (change! "cancel" 3 {:decision "Inspection no longer needed"}))))

(defn cancelled! []
  (fresh
    (fn []
      (should= :cancelled (:state (manage! (command "show"))))
      (should= (g/get :radio) (work (:id (g/get :radio)))))))

(defn intrude! []
  (fresh
    (fn []
      (let [guest (f/open! "cabin" :mate)]
        (g/assoc! :attempts (mapv #(f/raw guest %)
                                  [{:op "list"} (command "show") {:op "show" :id "missing"}
                                   (assoc (command "cancel") :revision 1 :decision "Stop")]))))))

(defn denied! []
  (let [attempts (g/get :attempts)]
    (should (apply = attempts))
    (should (every? :isError attempts))
    (should (every? #(nil? (:result %)) attempts))
    (untouched!)))
