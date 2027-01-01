(ns isaac.agenda.interests-spec
  (:require
    [isaac.agenda.interests :as sut]
    [isaac.agenda.journal :as j]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [around describe it should= should-throw]]))

(describe "interests"
  (around [it]
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (it)))

  (it "allows learning a subject but refuses authority from conversation"
    (let [id (:id (sut/create! "mate" "Sailing" "harbor"))
          request {:interest id :scope "harbor" :effect :search}]
      (should= false (sut/allowed? (j/state "mate") {} request))
      (should-throw Exception (sut/edit! "mate" id 1 {:grant {:enabled true}}))
      (sut/edit! "mate" id 1 {:subject "Sailing and racing"})
      (should-throw Exception (sut/edit! "mate" id 1 {:paused? false}))
      (should= "harbor" (:party (get (j/state "mate") [:interest id])))))
  (it "keeps prose advisory and restricts releases to the named party"
    (let [action {:requested? true :scope "lamp" :effect :write}
          allowed #(sut/allowed? (j/state "mate") {:requested #{["lamp" :write]}} action)
          add #(sut/restrict! "mate" (merge {:scope "lamp" :note "Do not disturb" :release-by "captain"} %))]
      (add {})
      (should= true (allowed))
      (let [rule (add {:deny #{:write}})]
        (should= false (allowed))
        (should-throw Exception (sut/release! "mate" (:id rule) "other"))
        (sut/release! "mate" (:id rule) "captain")
        (should= true (allowed))))))
