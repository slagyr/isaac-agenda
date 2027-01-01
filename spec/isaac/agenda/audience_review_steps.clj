(ns isaac.agenda.audience-review-steps
  (:require [gherclj.core :as g :refer [defgiven defwhen defthen helper!]]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [isaac.agenda.audience-review :as p]
            [speclj.core :refer [should=]]))

(helper! isaac.agenda.audience-review-steps)

(defn render [reader] (p/render reader p/catalog identity))

(defn step0 []
  (g/assoc! :filesystem (fs/mem-fs))
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (should= [:first :notice] (render p/first-reader))
    (should= [:second :notice] (render p/second-reader))
    (g/assoc! :old (p/select-rows p/first-reader p/catalog identity))))

(defgiven "two private contacts and a channel use one crew" isaac.agenda.audience-review-steps/step0)

(defn step1 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (g/assoc! :current p/channel)))

(defwhen "the synthetic reader switches from the first contact to the channel" isaac.agenda.audience-review-steps/step1)

(defn step2 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (let [reader (g/get :current)]
      (should= [] (p/display reader (g/get :old)))
      (should= [:notice] (p/render reader p/catalog
                                    (fn [rows] (should= [:notice] (mapv :id rows)) rows))))))

(defthen "only authorized shared material reaches ranking and rendering" isaac.agenda.audience-review-steps/step2)

(defn step3 []
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (should= [:notice] (render p/delegate))
    (should= [] (render (assoc p/operator :purpose :viewer)))
    (should= [:first :second :notice :mixed] (render p/operator))))

(defthen "a delegate and an ordinary viewer cannot inherit operator access" isaac.agenda.audience-review-steps/step3)
