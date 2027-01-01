(ns isaac.agenda.commitments-spec
  (:require
    [isaac.agenda.commitments :as sut]
    [isaac.agenda.capture-fixture :as f]
    [isaac.agenda.capture :as capture]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [around describe it should= should-throw]]))

(describe "commitments"
  (around [it]
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (it)))

  (it "requires a specific current promise, recipient agreement and unambiguous local time"
    (f/install! (fs/instance) "/ship")
    (let [id (:result (f/call! f/request f/host))
          cmd {:id id :revision 1 :op :revise :what "Call the dock" :due-at {:days 1 :time "16:00"}}
          host {:now "2030-05-13T16:00:00Z" :zone "America/Phoenix"
                :agreement {:kind :contact :id "cordelia" :authenticated true}}
          edit #(sut/edit! "engineer" %1 %2)]
      (doseq [bad [(dissoc cmd :id) (assoc cmd :revision 2) (assoc cmd :recipient {}) (assoc cmd :source :calls)]]
        (should-throw Exception (edit bad host)))
      (should-throw Exception (edit cmd (dissoc host :agreement)))
      (should-throw Exception (edit cmd (assoc-in host [:agreement :id] "other")))
      (should= "2030-05-14T23:00:00Z" (:due-at (edit cmd host)))
      (should-throw Exception (edit cmd host))
      (should= "Call the dock" (:what (first (capture/open-promises (fs/instance) "/ship" "engineer"))))
      (should= :withdrawn (:state (edit {:id id :revision 2 :op :withdrawn} host)))
      (should= [] (capture/open-promises (fs/instance) "/ship" "engineer"))
      (should= id (:result (f/call! f/request f/host)))
      (should= 3 (:revision (sut/find! "engineer" id)))))
  (it "rejects gaps and folds"
    (doseq [[day time] [["2026-03-08" "02:30"] ["2026-11-01" "01:30"]]]
      (should-throw Exception (sut/resolve-time {:days 0 :time time}
                                               {:now (str day "T12:00:00Z") :zone "America/New_York"}))))
  (it "closes kept and missed promises separately"
    (f/install! (fs/instance) "/ship")
    (doseq [op [:kept :missed]]
      (let [id (:result (f/call! (assoc f/request "what" (name op)) f/host))]
        (should= op (:state (sut/edit! "engineer" {:op op :id id :revision 1} {:now "2030-05-15T00:00:00Z"})))))))
