(ns isaac.agenda.manage-spec
  (:require [isaac.agenda.goals :as goals]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agent.tool.registry :as registry]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [around describe it should should= should-not-contain]]))

(describe "Named Lido goal management"
  (around [it] (f/fresh (fs/mem-fs) it))

  (it "matches the original token principal across host sessions and returns only plan fields"
    (let [source (f/open! "bridge" :captain)
          id (f/create! source f/plan)
          host (f/open! "dock" :captain)
          view (f/call! host {"op" "show" "id" id})]
      (should= false (:log-arguments? (registry/lookup "agenda__manage")))
      (should= f/plan (select-keys view (keys f/plan)))
      (should= [id] (mapv :id (:goals (f/call! host {:op "list"}))))
      (doseq [term [":history" "lido-bridge" ":owner" ":turn" ":session"]]
        (should-not-contain term (pr-str view)))
      (should (:isError (registry/execute "agenda__manage" {:op "list"} #{"agenda__goal"})))
      (f/install! nil)
      (should (:isError (f/raw host {:op "list"})))
      (f/install! "mate")
      (should= [] (:goals (f/call! (f/open! "new" :mate) {:op "list"})))))

  (it "refuses spoofed host fields, delegation, mixed routes and missing or changed originals"
    (let [id (f/create! (f/open! "bridge" :captain) f/plan)
          host (f/open! "dock" :captain)
          show {:op "show" :id id}
          denied (f/raw host (assoc show :id "missing"))
          store (f/store)
          current (turns/read-turn store "dock")]
      (should (:isError denied))
      (should= denied (f/raw (assoc host :session-key "wrong") show))
      (should= denied (f/raw (f/open! "guest" :mate)
                             (assoc show :request_id "dock" :caller_crew "engineer" :session_key "lido-dock")))
      (doseq [change [{:crew "other"} {:state :finished} {:from nil} {:for {:kind :crew :id "mate"}}
                      {:from {:kind :handle :id :captain :authenticated true}}
                      {:origin {:kind :lido :parent "child"}} {:origin {:kind :discord}}
                      {:from {:kind :http :id :captain :authenticated false}}]]
        (turns/swap-turn! store "dock" (constantly (merge current change)))
        (should= denied (f/raw host show))
        (should= denied (f/raw host {:op "list"})))
      (turns/swap-turn! store "dock" (constantly current))
      (should= id (:id (f/call! host show)))
      (turns/update-turn! store "bridge" {:from {:kind :http :id :mate}})
      (should= denied (f/raw host show))
      (should= [] (:goals (f/call! host {:op "list"})))))

  (it "keeps other principals, local plans, input-based checks and dependencies outside the list"
    (let [host (f/open! "dock" :captain)
          other (f/create! (f/open! "cabin" :mate) f/plan)
          local (:id (goals/submit! "engineer" (assoc f/plan :op :create)))]
      (doseq [extra [{:inputs {"boat" "1"}} {:needs [local]}]]
        (goals/submit! "engineer" (merge f/plan extra {:op :create}) host))
      (should= [] (:goals (f/call! host {:op "list"})))
      (doseq [id [local other]]
        (should (:isError (f/raw host {:op "pause" :id id :revision 1 :decision "Hold"}))))))

  (it "requires explicit, current, narrowly scoped changes and rejects stale evidence"
    (let [host (f/open! "dock" :captain)
          id (f/create! host f/plan)
          cmd {:op "revise" :id id :revision 1 :decision "Approved"}]
      (doseq [bad [cmd (assoc cmd :wake " ") (assoc cmd :revision 0)
                   (assoc cmd :wake "Now" :owner "other") (assoc cmd :inputs {})
                   (assoc cmd :op "link") (assoc cmd :op "pause" :state "verified")]]
        (should (:isError (f/raw host bad))))
      (let [result (f/call! host (assoc cmd :wake "Now" :next-action "Count safely"))]
        (should= "Approved" (:decision result))
        (should= 2 (:revision result))
        (should= "Now" (:wake result)))
      (should (:isError (f/raw host (assoc cmd :op "pause"))))
      (should (:isError (f/raw host {:op "evidence" :id id :revision 1 :criterion "Boats counted" :finding "Six"})))
      (should= 2 (count (:history (first (goals/list-goals "engineer")))))))

  (it "pages active summaries and hides closed results until requested"
    (let [host (f/open! "dock" :captain)
          ids (mapv #(f/create! host (assoc f/plan :outcome (str "Review " %))) (range 11))
          page (f/call! host {:op "list"})]
      (should= (subvec ids 0 10) (mapv :id (:goals page)))
      (should= 10 (:next-offset page))
      (should= [(peek ids)] (mapv :id (:goals (f/call! host {:op "list" :offset 10}))))
      (should= [] (:goals (f/call! host {:op "list" :closed true})))
      (should-not-contain ":evidence" (pr-str page))
      (doseq [bad [{:offset -1} {:closed "yes"} {:id (first ids)}]]
        (should (:isError (f/raw host (assoc bad :op "list"))))))))

(describe "Crew goals across comms"
  (around [it] (f/fresh (fs/mem-fs) it))

  (it "keeps existing goals even when the originating turn is gone"
    (let [origin (f/open! "old" :mate)
          id (f/create! origin f/plan)
          host (f/unidentified! "next")]
      (fs/delete (fs/instance) "/ship/turns/old.edn")
      (f/crew-mode!)
      (should= [id] (mapv :id (:goals (f/call! host {:op "list"}))))
      (should= :paused (:state (f/call! host {:op "pause" :id id :revision 1 :decision "Hold"})))
      (should (:isError (f/raw host {:op "cancel" :id id :revision 1 :decision "Stale"})))
      (f/configure! {:crew-goals false})
      (should (:isError (f/raw host {:op "list"})))))

  (it "still needs a matching active turn and the actual crew's tool grant"
    (f/crew-mode!)
    (let [host (f/unidentified! "now")
          id (f/create! host f/plan)
          cmd {:op "show" :id id}]
      (should= id (:id (f/call! host cmd)))
      (should (:isError (registry/execute "agenda__manage" cmd #{"agenda__goal"} nil nil {:host-context host})))
      (doseq [change [{:caller-crew "lookout"} {:session-key "elsewhere"} {:request-id "absent"}]]
        (should (:isError (f/raw (merge host change) {:op "list"}))))
      (turns/update-turn! (f/store) "now" {:state :finished})
      (should (:isError (f/raw host cmd)))))

  (it "does not override an operator's existing login restriction or expose operator plans"
    (let [host (f/unidentified! "now")
          local (:id (goals/submit! "engineer" (assoc f/plan :op :create)))]
      (f/create! host f/plan)
      (f/configure! {:crew-goals true :lido-owner "captain"})
      (should (:isError (f/raw host {:op "list"})))
      (f/crew-mode!)
      (should (:isError (f/raw host {:op "show" :id local})))
      (should= 1 (count (:goals (f/call! host {:op "list"})))))))
