(ns isaac.agenda.investigation-review-spec
  (:require [cheshire.core :as json]
            [isaac.agenda.awareness :as awareness]
            [isaac.agenda.budget :as budget]
            [isaac.agenda.capture :as capture]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.investigation-fixture :as f]
            [isaac.agenda.investigation-review-fixture :as r]
            [isaac.agenda.journal :as j]
            [isaac.agenda.manage-fixture :as m]
            [isaac.agent.turn.store :as turns]
            [speclj.core :refer [describe it should= should-contain should-not-contain should-throw]]))

(defn- promote! [plan] (f/raw (r/args "promote") (pr-str plan)))
(defn- execute! [id effect operation cost]
  (budget/execute! "engineer"
    (cond-> {:goal id :revision 1 :scope "preview" :effect effect :operation operation}
      (= effect :model) (assoc :input 0 :cached 0 :output cost))
    {:now #(str f/at)}
    (constantly {:done? true :tokens cost})))

(describe "Investigation review"
  (it "keeps evidence, accepts an identical retry and rejects conflicting or invalid decisions"
    (f/fresh
      (fn [id _]
        (f/configure! id f/grant)
        (f/report! "build-42")
        (should= [1 ""] (f/raw (r/args "dismiss") ""))
        (f/tick!)
        (let [[row] (f/results)
              args (r/args "acknowledge")]
          (should= [row] (f/command r/pending ""))
          (should-contain "#1" (second (f/raw ["investigations" "engineer"] "")))
          (should-contain "Acknowledged" (second (f/raw args "")))
          (let [decision (r/decide! "acknowledge")]
            (should= :acknowledged (:state decision))
            (should= (:findings row) (:findings decision))
            (should= [decision] (f/results))
            (should= (:reviewed-at decision)
                     (:reviewed-at (json/parse-string (second (f/raw (conj args "--json") "")) true))))
          (should= [] (f/command r/pending ""))
          (doseq [bad [(r/args "dismiss") (assoc args 2 "0") (assoc args 2 "1x")
                       (assoc args 1 "other") (conj args "--pending")]]
            (should= [1 ""] (f/raw bad "")))))))

  (it "recovers an interrupted promotion without creating another goal or accepting changed terms"
    (f/fresh
      (fn [id calls]
        (r/ready! id)
        (let [publish capture/publish!]
          (with-redefs [capture/publish! (fn [disk path event]
                                     (publish disk path event)
                                     (when (= :create (get-in event [:command :op]))
                                       (throw (ex-info "Crash after goal publication" {}))))]
            (should= [1 ""] (promote! r/plan))))
        (should= :promoting (:state (first (f/results))))
        (should= [1 ""] (promote! (assoc r/plan :outcome "Different")))
        (let [row (r/decide! "promote")
              [old new :as all] (goals/list-goals "engineer")]
          (should= 2 (count all))
          (should= (:id new) (:follow-up row))
          (should= [(:id old)] (:needs new))
          (should= :verified (:state old))
          (should= row (r/decide! "promote"))
          (should= [] @calls)
          (should-throw Exception (execute! (:id new) :write "change" 0))
          (should-throw Exception (execute! (:id new) :model "analyze" 1))
          (should= true (:done? (execute! (:id new) :read "check" 0)))
          (f/pause! id)
          (should-throw Exception (execute! (:id new) :read "check2" 0))))))

  (it "rejects missing authority, invalid plans and wider grants before changing the finding"
    (f/fresh
      (fn [id _]
        (r/ready! id)
        (doseq [plan [(dissoc r/plan :limit) (dissoc r/plan :effects)
                      (assoc r/plan :review-at "yesterday") (assoc r/plan :scope "other")
                      (assoc r/plan :effects #{:read :write})
                      (assoc r/plan :effects #{:read :model} :limit 1)]]
          (should= [1 ""] (promote! plan)))
        (f/pause! id)
        (should= [1 ""] (promote! r/plan))
        (should= [:review] (mapv :state (f/results)))
        (should= 1 (count (goals/list-goals "engineer"))))))

  (it "charges follow-up work to the prior account and enforces the narrower limit"
    (f/fresh
      (fn [id _]
        (f/configure! id (assoc f/model :limit 1200))
        (f/report! "build-42")
        (f/tick!)
        (let [plan (assoc r/plan :effects #{:read :model} :limit 100)]
          (should= [1 ""] (promote! (assoc plan :limit 201)))
          (let [row (f/command (r/args "promote") (pr-str plan))
                child (:follow-up row)]
            (should= 1000 (:spent row))
            (should= (:goal row) (budget/account-id (j/state "engineer") child))
            (f/configure! id (assoc f/model :limit 1200))
            (should-throw Exception (execute! child :model "today" 1))
            (let [run (fn [n] (budget/execute! "engineer"
                                {:goal child :revision 1 :scope "preview" :effect :model
                                 :operation "tomorrow" :input 0 :cached 0 :output n}
                                {:now #(str (.plusSeconds f/at 86400))}
                                (constantly {:tokens n})))]
              (should= 100 (:tokens (run 100)))
              (should-throw Exception (run 1)))
            (should= 1100 (:spent (first (f/results))))
            (f/configure! id nil)
            (should-throw Exception (execute! child :read "again" 0)))))))

  (it "describes an empty pending list accurately and keeps the complete history"
    (f/fresh
      (fn [id _]
        (r/ready! id)
        (r/decide! "dismiss")
        (should-contain "No pending investigations" (second (f/raw r/pending "")))
        (should= [:dismissed] (mapv :state (f/results))))))

  (it "does not replace a topical goal or claim a notification on an ineligible turn"
    (f/fresh
      (fn [id _]
        (r/ready! id)
        (r/enable! {:cli true})
        (let [host (r/turn! "topic" {:kind :cli} {:kind :cli})]
          (goals/submit! "engineer" (assoc m/plan :op :create) host)
          (turns/update-turn! (m/store) "topic" {:input "How are the lifeboats?"})
          (should-contain "lifeboats" (awareness/note host))
          (should= nil (awareness/note (r/turn! "shared" {:kind :discord} {:kind :cli})))
          (should-contain "investigation" (r/local! "fresh"))))))

  (it "rechecks the exact scope and revision before spending a promoted allowance"
    (f/fresh
      (fn [id _]
        (r/ready! id)
        (let [child (:follow-up (r/decide! "promote"))
              req {:goal child :revision 1 :scope "preview" :effect :read :operation "inspect"}
              invoke #(budget/execute! "engineer" % {:now (fn [] (str f/at))} (constantly {:done? true}))]
          (should-throw Exception (invoke (assoc req :scope "unrelated")))
          (goals/submit! "engineer" {:op :revise :id child :revision 1 :decision "Different work"})
          (should-throw Exception (invoke req))
          (should-throw Exception (invoke (assoc req :revision 2)))))))

  (it "offers only a generic notice to a configured direct operator once per finding"
    (f/fresh
      (fn [id _]
        (r/ready! id)
        (m/configure! {:crew-goals true :goal-awareness true})
        (should= nil (r/local! "off"))
        (r/enable! {:lido-owner "captain"})
        (should= nil (r/local! "wrong-channel"))
        (should= nil (awareness/note (r/turn! "unknown" {:kind :lido} {:kind :http :id :mate})))
        (let [host (r/turn! "owner" {:kind :lido} {:kind :http :id :captain})]
          (turns/update-turn! (m/store) "owner" {:parent "other"})
          (should= nil (awareness/note host))
          (turns/update-turn! (m/store) "owner" {:parent nil})
          (let [text (awareness/note host)]
            (should-contain "investigation" text)
            (doseq [secret ["preview" "build-42" "space" (:goal (first (f/results)))]]
              (should-not-contain secret text))
            (should= text (awareness/note host))
            (should= nil (awareness/note (r/turn! "other" {:kind :lido} {:kind :http :id :captain})))
            (r/decide! "dismiss")
            (should= nil (awareness/note host))))))))
