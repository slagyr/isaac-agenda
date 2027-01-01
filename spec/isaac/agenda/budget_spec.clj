(ns isaac.agenda.budget-spec
  (:require
    [isaac.agenda.budget :as sut]
    [isaac.agenda.budget-fixture :as f]
    [isaac.agenda.goals :as goals]
    [isaac.agenda.journal :as j]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [around describe it should= should-throw]]))

(describe "budget"
  (around [it]
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (it)))

  (it "charges every attempt and stops on uncertain costs while retaining findings"
    (let [{:keys [request host goal]} (f/start!)
          call #(sut/execute! "mate" %1 host %2)
          small (assoc request :input 100 :cached 20 :output 80)]
      (doseq [bad [(dissoc small :output) (assoc small :cached -1) (assoc small :input 4000)]]
        (should-throw Exception (call bad identity)))
      (call small (fn [_] {:tokens 140 :finding "Lens intact"}))
      (should-throw Exception (call small (fn [_] (throw (ex-info "Timeout" {})))))
      (should-throw Exception (call small identity))
      (let [account (get (j/state "mate") [:account goal])]
        (should= 400 (:spent account))
        (should= ["Lens intact"] (:findings account)))))
  (it "requires fresh approval for the exact operation and revision and never repeats a completed write"
    (let [{:keys [host policy goal]} (f/start!) calls (atom 0)
          op {:goal goal :revision 1 :scope "lamp" :effect :write :operation "replace"}
          write #(sut/execute! "mate" % host (fn [_] (swap! calls inc) {:done? true}))]
      (should-throw Exception (write op))
      (swap! policy assoc :approved #{op})
      (should-throw Exception (write (assoc op :operation "discard")))
      (write op)
      (should-throw Exception (write op))
      (goals/submit! "mate" {:op :revise :id goal :revision 1 :decision "New plan"})
      (should-throw Exception (write op))
      (should-throw Exception (write (assoc op :revision 2)))
      (should= 1 @calls)))
  (it "shares the daily ceiling across investigations and refuses a disabled grant"
    (let [{:keys [host request policy interest]} (f/start!) other (f/goal! "Check dock")]
      (sut/open! "mate" other interest host)
      (sut/execute! "mate" request host (constantly {:tokens 1700}))
      (should-throw Exception (sut/execute! "mate" (assoc request :goal other) host identity))
      (swap! policy assoc-in [:grants interest :enabled] false)
      (should-throw Exception (sut/execute! "mate" (assoc request :goal other :input 0) host identity)))))
