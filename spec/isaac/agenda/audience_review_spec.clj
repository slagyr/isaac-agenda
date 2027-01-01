(ns isaac.agenda.audience-review-spec
  (:require [isaac.agenda.audience-review :as policy]
            [speclj.core :refer [describe it should=]]))

(describe "Synthetic audience model only"
  (it "filters before ranking, including derived records, and excludes unknown provenance"
    (let [ranked (atom [])
          rank #(do (reset! ranked (mapv :id %)) %)]
      (should= [:first :notice] (policy/render policy/first-reader policy/catalog rank))
      (should= [:first :notice] @ranked)
      (should= [:second :notice] (policy/render policy/second-reader policy/catalog identity))
      (doseq [bad [nil {} {:crew "mate"} (assoc policy/first-reader :audience nil)
                   (assoc policy/first-reader :authenticated false)]]
        (should= [] (policy/render bad policy/catalog identity)))))
  (it "requires explicit audit authority, which cannot flow into model prompts"
    (should= [:first :second :notice :mixed] (policy/render policy/operator policy/catalog identity))
    (should= [] (policy/render (assoc policy/operator :purpose :model) policy/catalog identity))
    (should= [] (policy/render (dissoc policy/operator :audit?) policy/catalog identity)))
  (it "rechecks the generation and revocations before rendering and limits delegated material"
    (let [selected (policy/select-rows policy/first-reader policy/catalog identity)]
      (should= [] (policy/display (update policy/first-reader :generation inc) selected))
      (should= [] (policy/display (assoc policy/first-reader :audience #{}) selected))
      (should= [:notice] (policy/render policy/delegate policy/catalog identity))
      (should= [] (policy/render (dissoc policy/delegate :assignment) policy/catalog identity))))
  (it "rejects broken provenance chains before scoring"
    (doseq [sources [nil [] [:missing] [:self] [:legacy :share]]]
      (should= [] (policy/render policy/channel [{:id :self :sources sources}] identity)))))
