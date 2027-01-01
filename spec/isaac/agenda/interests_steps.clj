(ns isaac.agenda.interests-steps
  (:require [gherclj.core :as g :refer [defgiven defwhen defthen helper!]]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.agenda.interests :as i]
            [isaac.agenda.journal :as j]
            [isaac.agenda.goals :as goals]
            [speclj.core :refer [should=]]))

(helper! isaac.agenda.interests-steps)

(defn allowed [scope effect requested?]
  (let [id (g/get :id)]
    (i/allowed? (j/state "engineer")
                {:requested #{["beacon" :read] ["beacon" :write]}
                 :grants {id {:enabled true :scope "beacon" :effects #{:read :write}}}}
                {:interest id :scope scope :effect effect :requested? requested?})))

(defn step0 []
  (g/assoc! :filesystem (fs/mem-fs))
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (g/assoc! :id (:id (i/create! "engineer" "Beacon certificate" "harbor")))
    (i/restrict! "engineer" {:scope "beacon" :deny #{:write} :release-by "captain" :note "Freeze"})
    (let [goal (goals/submit! "engineer" {:op :create :outcome "Inspect" :done-when ["Checked"]
                                          :next-action "Read" :wake "Docked" :review-at "2030-04-01T00:00:00Z"})
          submit #(goals/submit! "engineer" (assoc % :id (:id goal) :revision 1))]
      (submit {:op :evidence :criterion "Checked" :uses [] :finding "Valid"})
      (submit {:op :verify}))))

(defgiven "a standing restriction protects the beacon" isaac.agenda.interests-steps/step0)

(defn step1 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (goals/submit! "engineer" {:op :create :outcome "Renew" :done-when ["Valid"]
                               :next-action "Read" :wake "Alert" :review-at "2030-05-01T00:00:00Z"})
    (i/edit! "engineer" (g/get :id) 1 {:subject "All certificates"})))

(defwhen "a month passes and the crew broadens the subject" isaac.agenda.interests-steps/step1)

(defn step2 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (should= false (allowed "dock" :read false))
    (should= true (allowed "beacon" :read false))
    (should= false (allowed "beacon" :write false))))

(defthen "the operator grant is still limited to the beacon" isaac.agenda.interests-steps/step2)

(defn step3 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (i/edit! "engineer" (g/get :id) 2 {:paused? true})
    (should= false (allowed "beacon" :read false))
    (should= true (allowed "beacon" :read true))
    (should= false (allowed "beacon" :write true))))

(defthen "pausing stops initiative and requested work still respects the rule" isaac.agenda.interests-steps/step3)
