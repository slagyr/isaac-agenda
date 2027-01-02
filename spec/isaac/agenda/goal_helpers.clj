(ns isaac.agenda.goal-helpers
  (:require
    [clojure.edn :as edn]
    [gherclj.core :as g]
    [isaac.agenda.cli]
    [isaac.agenda.goals :as goals]
    [isaac.agent.tool.registry :as registry]
    [isaac.agent.turn.store :as turns]
    [isaac.foundation.cli.api :as cli]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [should should= should-not should-throw]]))

(def repair {:outcome "Restore the beacon" :done-when ["Light checked"]
             :next-action "Inspect the lamp" :wake "After docking" :review-at "2030-05-14T16:00:00Z"})

(defn- submit! [command & [host]]
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (goals/submit! "engineer" command host)))

(defn- read-goals [crew]
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (edn/read-string (with-out-str
                       (should= 0 (cli/run :agenda {:root "/ship" :_raw-args ["goals" crew "--edn"]}))))))

(defn- current [id] (first (filter #(= id (:id %)) (read-goals "engineer"))))
(defn- departure [] (current (g/get :departure)))
(defn- store [] (turns/file-store (g/get :filesystem) "/ship"))

(defn repair! []
  (turns/submit! (store) {:id "lamp" :session "workshop" :state :running :from {:kind :submit}})
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (registry/register! (assoc (goals/goal-tool {}) :name "agenda__goal"))
    (let [host {:caller-crew "engineer" :session-key "workshop" :request-id "lamp"}
          result (registry/execute "agenda__goal" repair #{"agenda__goal"} nil nil {:host-context host})]
      (should (parse-uuid (:result result)))
      (g/assoc! :repair (current (:result result))))))

(defn reloaded! []
  (let [[goal] (read-goals "engineer")]
    (should= repair (select-keys goal (keys repair)))
    (should= "engineer" (:owner goal))
    (should= [] (:commitments goal))
    (should-not (:requester goal))))

(defn isolated! [] (should= [] (read-goals "lookout")))
(defn unchanged! [] (should= (g/get :repair) (current (:id (g/get :repair)))))

(defn ready! []
  (turns/update-turn! (store) "tide" {:state :running})
  (let [host {:request-id "tide" :session-key "bridge"}
        plan (assoc repair :op :create :outcome "Save a departure handoff"
                    :next-action "Check the meals" :wake "When stock is counted"
                    :done-when ["Stock" "Shortage"] :inputs {"lot" "A" "passengers" "8"})
        id (:id (submit! plan host))]
    (g/assoc! :departure id)
    (submit! {:op :evidence :id id :revision 1 :criterion "Stock" :uses ["lot"] :finding "Seven meals"} host)
    (submit! {:op :evidence :id id :revision 1 :criterion "Shortage" :uses ["lot" "passengers"]
              :finding "One short"} host)))

(defn correct! []
  (turns/submit! (store) {:id "dock" :session "jetty" :state :running :from {:kind :contact :id "cordelia"}})
  (submit! {:op :revise :id (g/get :departure) :revision 1 :inputs {"lot" "A" "passengers" "7"}
            :decision "A passenger cancelled" :next-action "Recheck the shortage"}
           {:request-id "dock" :session-key "jetty"}))

(defn retained! []
  (let [{:keys [revision evidence history]} (departure)]
    (should= 2 revision)
    (should= {"Stock" {:finding "Seven meals" :revision 1 :uses ["lot"]}} evidence)
    (should= #{"tide" "dock"} (set (map :turn history)))
    (should= "One short" (get-in history [2 :command :finding]))
    (should= "A passenger cancelled" (get-in history [3 :command :decision]))))

(defn- verify! [id revision] (submit! {:op :verify :id id :revision revision}))
(defn stale! [] (should-throw Exception (verify! (g/get :departure) 1)))
(defn verify-departure! [] (verify! (g/get :departure) (:revision (departure))))
(defn refused! [] (should-throw Exception (verify-departure!)))
(defn verified! [] (should= :verified (:state (departure))))

(defn recheck! []
  (submit! {:op :evidence :id (g/get :departure) :revision 2 :criterion "Shortage"
            :uses ["lot" "passengers"] :finding "No shortage"})
  (verify-departure!))

(defn link! []
  (submit! {:op :link :id (g/get :departure) :revision 1 :commitment (:result (g/get :result))}))

(defn linked! []
  (verified!)
  (should= 2 (count (set (:commitments (departure))))))

(defn- need! [id required]
  (submit! {:op :revise :id id :revision 1 :decision "Check the beacon before sailing" :needs [required]}))

(defn prerequisite! [] (need! (g/get :departure) (:id (g/get :repair))))
(defn cycle! [] (should-throw Exception (need! (:id (g/get :repair)) (g/get :departure))))

(defn verify-repair! []
  (let [id (:id (g/get :repair))]
    (submit! {:op :evidence :id id :revision 1 :criterion "Light checked" :uses [] :finding "Lamp lit"})
    (verify! id 1)))
