(ns isaac.agenda.observation-spec
  (:require
    [isaac.agenda.observation :as sut]
    [isaac.agenda.capture-fixture :as f]
    [isaac.agenda.commitments :as c]
    [isaac.agenda.observation-fixture :as o]
    [isaac.agenda.journal :as j]
    [isaac.agent.turn.store :as turns]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [around describe it should=]]))

(describe "observation"
  (around [it]
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (it)))

  (it "defaults off, refuses disallowed providers or oversized prompts and limits checks to one per turn"
    (let [ctx (o/setup! "Call me tomorrow" "I will call tomorrow")
          calls (atom 0)
          host (assoc o/host :check! (fn [_] (swap! calls inc) {:issues [:missing] :input 30 :output 10}))]
      (should= nil (sut/observe! ctx {}))
      (doseq [bad [{:settings (constantly nil)} {:permitted? (constantly false)}
                   {:estimate (constantly 1801)} {:settings (constantly (assoc o/settings :daily 100))}]]
        (should= nil (sut/observe! ctx (merge host bad))))
      (should= 0 @calls)
      (should= [:missing] (:issues (sut/observe! ctx host)))
      (should= nil (sut/observe! ctx host))
      (should= 1 @calls)))
  (it "checks a saved amendment against its exact predecessor and excludes unrelated writes"
    (let [ctx (o/setup! "Move it to five" "I moved the call to five")
          record (:result (f/call! f/request f/host))
          seen (atom nil)
          check (fn [payload] (reset! seen payload) {:issues [] :input 400 :output 15})]
      (f/call! (assoc f/request "what" "Other") f/host)
      (c/edit! "engineer" {:id record :revision 1 :op :revise :when "17:00 local"}
               {:turn "today" :now (:now ctx) :agreement (:recipient (c/find! "engineer" record))})
      (should= [] (:issues (sut/observe! ctx (assoc o/host :check! check))))
      (should= [1 2] (mapv :revision (get-in @seen [:data :records 0 :versions])))
      (should= 1 (count (get-in @seen [:data :records])))
      (should= "cordelia" (get-in @seen [:data :recipient]))
      (should= (:now ctx) (get-in @seen [:data :now]))))
  (it "withholds foreign content and refuses to use suggestions as executable commands"
    (let [ctx (o/setup! "Report" "I'll report")
          _ (turns/update-turn! (turns/file-store (fs/instance) "/ship") "tide-1" {:for {:kind :contact :id "other" :authenticated true}})
          record (:result (f/call! f/request f/host))
          seen (atom nil)]
      (c/edit! "engineer" {:id record :revision 1 :op :withdrawn} {:turn "today" :now (:now ctx)})
      (sut/observe! ctx (assoc o/host :check! (fn [p] (reset! seen p) {:issues [:execute]})))
      (should= [{:foreign-recipient true}] (get-in @seen [:data :records]))
      (should= :unknown (:state (get (j/state "engineer") [:observation "today"])))
      (should= :withdrawn (:state (c/find! "engineer" record))))))
