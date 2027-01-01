(ns isaac.agenda.assignments-spec
  (:require
    [isaac.agenda.assignments :as sut]
    [isaac.agenda.assignment-fixture :as f]
    [isaac.agenda.commitments :as c]
    [isaac.agenda.journal :as j]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [around describe it should= should-throw]]))

(describe "assignments"
  (around [it]
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (it)))

  (it "discloses only the task and selected evidence with current authorization"
    (let [{:keys [assignment host active report request goal]} (f/start!)
          share #(sut/share! "mate" % host)
          id (share assignment)
          view #(sut/view! "mate" id %1 %2)]
      (should-throw Exception (share (assoc assignment :helper "stranger")))
      (should-throw Exception (view "other" host))
      (should-throw Exception (view "lookout" (assoc host :authorized? (constantly false))))
      (should= (select-keys assignment [:task :evidence :by]) (view "lookout" host))
      (sut/work! "mate" id "lookout" request host (constantly {:tokens 1550}))
      (should= 2000 (get-in (j/state "mate") [[:account goal] :spent]))
      (swap! active disj "lookout")
      (should= :retired (sut/status "mate" id host))
      (should-throw Exception (view "lookout" host))
      (should= :open (:state (c/find! "mate" report)))))
  (it "surfaces a missed handoff and retirement without losing a delivery"
    (let [{:keys [assignment host clock active report]} (f/start!)
          id (sut/share! "mate" assignment host)]
      (reset! clock (:by assignment))
      (should= :missed (sut/status "mate" id host))
      (should-throw Exception (sut/complete! "mate" id "lookout" "Lit" host))
      (swap! active disj "mate")
      (should= :retired (sut/status "mate" id host))
      (should= "mate" (:owner (c/find! "mate" report)))))
  (it "commits completion before a failing optional observer, and rejects repeats"
    (let [{:keys [assignment host]} (f/start!)
          id (sut/share! "mate" assignment host)
          events (atom [])
          finish #(sut/complete! "mate" id "lookout" "Lit"
                                 (assoc host :notify! (fn [event] (swap! events conj event)
                                                        (throw (ex-info "Offline" {})))))]
      (should= :completed (finish))
      (should-throw Exception (finish))
      (should= [{:event :agenda/completed :id id}] @events))))
