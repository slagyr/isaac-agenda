(ns isaac.agenda.budget-fixture
  (:require [isaac.agenda.budget :as b]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.interests :as interests]))

(defn goal! [outcome]
  (:id (goals/submit! "mate" {:op :create :outcome outcome :done-when ["Checked"]
                              :wake "Alert" :next-action "Read" :review-at "2030-05-01T00:00:00Z"})))

(defn start! []
  (let [interest (:id (interests/create! "mate" "Lamp" "captain"))
        goal (goal! "Check")
        policy (atom {:daily 3000
                      :grants {interest {:enabled true :scope "lamp" :effects #{:model :write}
                                         :approval #{:write} :limit 2000}}})
        host {:policy #(deref policy) :now (constantly "2030-05-01T00:00:00Z")}]
    (b/open! "mate" goal interest host)
    {:goal goal :interest interest :host host :policy policy
     :request {:goal goal :revision 1 :scope "lamp" :effect :model :operation "inspect"
               :input 1000 :cached 500 :output 500}}))
