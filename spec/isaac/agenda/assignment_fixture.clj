(ns isaac.agenda.assignment-fixture
  (:require [isaac.agenda.budget-fixture :as b]
            [isaac.agenda.capture-fixture :as f]
            [isaac.agenda.goals :as goals]
            [isaac.foundation.fs :as fs]))

(defn start! []
  (let [{:keys [goal host] :as fixture} (b/start!)
        active (atom #{"mate" "lookout"})
        clock (atom "2030-05-01T00:00:00Z")
        _ (f/install! (fs/instance) "/ship")
        report (:result (f/call! f/request (assoc f/host :caller-crew "mate")))
        assignment {:goal goal :revision 1 :helper "lookout" :task "Inspect lens"
                    :evidence ["Lamp unlit"] :by "2030-05-02T00:00:00Z"}]
    (goals/submit! "mate" {:op :link :id goal :revision 1 :commitment report})
    (assoc fixture :report report :assignment assignment :active active :clock clock
           :host (assoc host :now #(deref clock) :active? #(contains? @active %)
                        :authorized? (fn [crew work] (and (= "mate" crew) (= assignment work)))))))
