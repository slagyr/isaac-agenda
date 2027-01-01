(ns isaac.agenda.journal-spec
  (:require
    [isaac.agenda.journal :as sut]

    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [around describe it should= should-throw]]))

(describe "journal"
  (around [it]
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (it)))

  (it "isolates owners and rejects gaps"
    (sut/change! "mate" (fn [_] [{[:a] 1} nil]))
    (sut/change! "mate" (fn [_] [{[:b] 2} nil]))
    (should= {[:a] 1 [:b] 2} (sut/state "mate"))
    (should= {} (sut/state "other"))
    (fs/delete (fs/instance) "/ship/agenda/mate/journal/1.edn")
    (should-throw Exception (sut/state "mate"))))
