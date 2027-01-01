(ns isaac.agenda.commitments-steps
  (:require [gherclj.core :as g :refer [defgiven defwhen defthen helper!]]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.agenda.capture-fixture :as f]
            [isaac.agenda.commitments :as c]
            [speclj.core :refer [should=]]))

(helper! isaac.agenda.commitments-steps)

(def host {:agreement {:kind :contact :id "cordelia" :authenticated true}
           :now "2030-05-13T00:00:00Z"})
(defn lookup [k] (c/find! "engineer" (g/get k)))

(defn step0 []
  (g/assoc! :filesystem (fs/mem-fs))
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (f/install! (fs/instance) "/ship")
    (doseq [k [:one :two]]
      (let [id (:result (f/call! (assoc f/request "what" (name k)) f/host))]
        (g/assoc! k id)
        (c/edit! "engineer" {:op :revise :id id :revision 1 :due-at "2030-05-14T16:00:00Z"} host)))))

(defgiven "two different promises are due at four" isaac.agenda.commitments-steps/step0)

(defn step1 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (c/edit! "engineer" {:op :revise :id (g/get :one) :revision 2
                         :what "Return keys" :useful-until "2030-05-14T17:00:00Z"} host)))

(defwhen "the recipient corrects one promise and the host restarts" isaac.agenda.commitments-steps/step1)

(defn step2 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (should= ["Return keys" 3] ((juxt :what :revision) (lookup :one)))
    (should= ["two" 2] ((juxt :what :revision) (lookup :two)))))

(defthen "only the agreed revision changes" isaac.agenda.commitments-steps/step2)

(defn step3 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (c/edit! "engineer" {:op :expired :id (g/get :one) :revision 3} {:now "2030-05-15T00:00:00Z"})
    (should= :expired (:state (lookup :one)))
    (should= 4 (count (c/history "engineer" (g/get :one))))
    (should= :open (:state (lookup :two)))))

(defthen "a late reminder expires without changing the other promise" isaac.agenda.commitments-steps/step3)
