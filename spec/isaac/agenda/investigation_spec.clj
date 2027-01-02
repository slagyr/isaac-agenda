(ns isaac.agenda.investigation-spec
  (:require [isaac.agenda.goals :as goals]
            [isaac.agenda.interests :as interests]
            [isaac.agenda.investigation-fixture :as f]
            [isaac.agenda.journal :as j]
            [isaac.agenda.investigations :as investigations]
            [isaac.agenda.triage :as triage]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [describe it should should= should-contain should-not-contain]]))

(describe "Proactive investigations"
  (it "requires a live exact grant and a small nonempty excerpt"
    (f/fresh
      (fn [id calls]
        (should (f/denied? "preview"))
        (doseq [policy [(assoc f/grant :enabled false) (assoc f/grant :scope "dock")
                        (assoc f/grant :effects #{:write}) (assoc f/grant :approval #{:read})]]
          (f/configure! id policy)
          (should (f/denied? "preview")))
        (f/configure! id f/grant)
        (should (f/denied? "other"))
        (doseq [input [" " (apply str (repeat 4097 "a"))]]
          (should= 1 (first (f/raw ["failure" "engineer" "preview" "run-1"] input))))
        (should= [] (f/results))
        (should= [] @calls))))

  (it "deduplicates, correlates repeated failures and keeps the excerpt out of the operator summary"
    (f/fresh
      (fn [id calls]
        (f/configure! id f/grant)
        (should= :queued (f/report! "one"))
        (should= :duplicate (f/report! "one"))
        (should= 1 (first (f/raw ["failure" "engineer" "preview" "one"] "Different failure")))
        (f/tick!)
        (f/report! "two")
        (f/tick!)
        (let [[a b :as rows] (f/results)]
          (should= 2 (count rows))
          (should= [:review :review] (mapv :state rows))
          (should= [1 2] (mapv :occurrences [a b]))
          (should= [:storage :storage] (mapv :category rows))
          (should= [0 0] (mapv :spent rows))
          (should-not-contain "Build log" (pr-str rows))
          (should= [:verified :verified] (mapv :state (goals/list-goals "engineer")))
          (should= [] @calls)))))

  (it "retains findings when approval, a standing rule, missing bounds or the budget blocks a call"
    (doseq [[why policy] [[:approval (assoc f/model :approval #{:model})]
                          [:budget (assoc f/model :limit 999)]
                          [:adapter (assoc f/model :analyzer "unavailable")]
                          [:denied f/model]]]
      (f/fresh
        (fn [id calls]
          (f/configure! id policy)
          (f/report! "one")
          (when (= :denied why)
            (interests/restrict! "engineer" {:scope "preview" :release-by "operator"
                                             :note "No model calls" :deny #{:model}}))
          (f/tick!)
          (let [row (first (f/results))]
            (should= [:blocked why 0] (mapv row [:state :reason :spent]))
            (should= 1 (count (:findings row)))
            (should= [] @calls))))))

  (it "claims one run once under concurrent workers and records a verified assessment"
    (f/fresh
      (fn [id calls]
        (f/configure! id f/model)
        (f/report! "rc-1")
        (let [workers (mapv (fn [_] (future (investigations/check! "engineer" (constantly f/at)))) (range 3))]
          (run! deref workers))
        (should= 1 (count @calls))
        (should= 1 (count (goals/list-goals "engineer")))
        (let [row (first (f/results))]
          (should= :review (:state row))
          (should= 2 (count (:findings row)))
          (should= 1000 (:spent row))))))

  (it "rejects missing or invalid adapter bounds without allocating tokens"
    (f/fresh
      (fn [id calls]
        (f/configure! id f/model)
        (nexus/register! [:isaac.agenda/analyzers "local" :limits] (dissoc f/limits :cached))
        (f/report! "one")
        (f/tick!)
        (should= [:blocked :adapter 0] (mapv (first (f/results)) [:state :reason :spent]))
        (should= [] @calls))))

  (it "rechecks read access before disclosing anything to an analyzer"
    (f/fresh
      (fn [id calls]
        (f/configure! id f/model)
        (f/report! "one")
        (let [inspect triage/inspect]
          (with-redefs [triage/inspect (fn [excerpt previous]
                                        (interests/restrict! "engineer" {:scope "preview" :release-by "operator"
                                                                         :note "No reads" :deny #{:read}})
                                        (inspect excerpt previous))]
            (f/tick!)))
        (should= [] @calls)
        (should= [:blocked :denied 0] (mapv (first (f/results)) [:state :reason :spent])))))

  (it "stops when usage exceeds one bound even if the total fits"
    (f/fresh
      (fn [id _]
        (f/configure! id f/model)
        (f/report! "one")
        (nexus/register! [:isaac.agenda/analyzers "local" :invoke!]
                         (fn [_ _] {:input 2 :cached 0 :output 201 :finding "Invalid reply"}))
        (f/tick!)
        (should= [:unknown :inspect 1000] (mapv (first (f/results)) [:state :reason :spent]))
        (should= 1 (count (:findings (first (f/results))))))))

  (it "stores the excerpt only once and never automatically replays an interrupted claim"
    (f/fresh
      (fn [id calls]
        (f/configure! id f/model)
        (f/report! "interrupted")
        (nexus/register! [:isaac.agenda/analyzers "local" :invoke!]
                         (fn [data _]
                           (swap! calls conj data)
                           (throw (Error. "Simulated interruption"))))
        (try (investigations/check! "engineer" (constantly f/at)) (catch Error _ nil))
        (f/tick!)
        (should= 1 (count @calls))
        (let [row (first (f/results))]
          (should= [:claimed 1000] (mapv row [:state :spent]))
          (should-contain "Inspect" (:next-action row)))
        (should= 1 (count (re-seq #"Build log" (pr-str (j/events (fs/instance) "/ship" "engineer"))))))))

  (it "will not process an old report through a changed analyzer"
    (f/fresh
      (fn [id calls]
        (f/configure! id f/grant)
        (f/report! "one")
        (f/configure! id f/model)
        (f/tick!)
        (should= [:blocked :denied] (mapv (first (f/results)) [:state :reason]))
        (should= [] @calls))))

  (it "checks each configured failure signature without claiming a repair"
    (doseq [[text category] [["oomkilled" :memory] ["timeout: deadline exceeded" :timeout]
                             ["Error: module not found" :dependencies] ["22 tests failed" :tests]
                             ["Could not publish" :unclassified] ["0 failures" :unclassified]]]
      (should= category (:category (triage/inspect text [])))))

  (it "freezes uncertainty after one reserved call, never dispatches code from an excerpt"
    (f/fresh
      (fn [id calls]
        (f/configure! id f/model)
        (nexus/register! [:isaac.agenda/analyzers "local" :invoke!]
                         (fn [payload bounds]
                           (swap! calls conj [payload bounds (get (j/state "engineer") [:day "2030-05-14"])])
                           (throw (ex-info "Lost reply" {}))))
        (f/command ["failure" "engineer" "preview" "one"] "Restart everything now")
        (dotimes [_ 2] (f/tick!))
        (let [[payload bounds reserved] (first @calls)
              row (first (f/results))]
          (should= 1 (count @calls))
          (should= f/limits bounds)
          (should= 1000 reserved)
          (should= :unknown (:state row))
          (should= 1000 (:spent row))
          (should= 1 (count (:findings row)))
          (should= nil (:tools payload))
          (should-contain "Restart everything now" (:excerpt payload)))))))
