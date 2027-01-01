(ns isaac.agenda.audience-review
  "Synthetic design fixture. The host is the only source of reader capabilities."
  (:require [clojure.set :as sets]))

(def first-reader {:authenticated true :principal :first :audience #{:first}
                   :purpose :model :generation 1})
(def second-reader (assoc first-reader :principal :second :audience #{:second}))
(def channel (assoc first-reader :audience #{:public} :generation 2))
(def operator (assoc first-reader :principal :operator :purpose :audit :audit? true :audience #{:operator}))
(def delegate (assoc first-reader :delegated? true :assignment #{:notice}))

(def sources {:private-a #{:first} :private-b #{:second}
              :share #{:first :second :public}})
(def catalog [{:id :first :sources [:private-a]}
              {:id :second :sources [:private-b]}
              {:id :notice :sources [:share]}
              {:id :mixed :sources [:private-a :private-b]}
              {:id :unknown :sources [:legacy]}])

(defn- audit? [{:keys [principal audience audit? purpose delegated?]}]
  (and (= principal :operator) (= audience #{:operator}) (true? audit?)
       (= purpose :audit) (not delegated?)))

(defn- visible? [{:keys [authenticated principal audience generation purpose delegated? assignment] :as reader}
                 {id :id lineage :sources}]
  (and (true? authenticated) principal (pos-int? generation)
       (set? audience) (seq audience)
       (seq lineage) (every? sources lineage)
       (or (audit? reader)
           (and (#{:model :viewer} purpose)
                (or (not delegated?) (contains? assignment id))
                (every? #(sets/subset? audience (sources %)) lineage)))))

(defn select-rows [reader rows rank]
  (let [eligible (filterv #(visible? reader %) rows)]
    {:reader reader :rows (if (seq eligible) (rank eligible) [])}))

(defn display [current {:keys [reader rows]}]
  (if (= current reader)
    (mapv :id (filter #(visible? current %) rows))
    []))

(defn render [reader rows rank]
  (display reader (select-rows reader rows rank)))
