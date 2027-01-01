(ns isaac.agenda.reply-spec
  (:require [isaac.agenda.journal :as journal]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agenda.outbound-fixture :as d]
            [isaac.agenda.reply-fixture :as r]
            [isaac.agenda.reviews :as reviews]
            [isaac.agent.comm.registry :as registry]
            [isaac.agent.turn.store :as turns]
            [speclj.core :refer [describe it should should= should-contain should-not-contain]])
  (:import (java.time Clock ZoneOffset)))

(describe "Reply to a check-in"
  (it "offers only a generic hint on the first direct turn and rechecks access before inspection"
    (d/fresh
      (fn [_]
        (r/send-review!)
        (let [host (r/reply! "What were we planning?" {})
              next-host (r/reply! "Forget it" {})
              before (d/plans)]
          (should (r/denied? host))
          (let [note (r/note host)]
            (should-contain "Possible reply" note)
            (doseq [secret [d/phone (:id (first before)) (:outcome (first before)) (:wake f/plan)]]
              (should-not-contain secret note))
            (should= note (r/note host)))
          (should= (:id (first before)) (:id (r/inspect! host)))
          (should= nil (r/note next-host))
          (should (r/denied? next-host))
          (should (r/denied? (assoc host :session-key "other")))
          (should (:isError (f/raw host {:op "review" :id (:id (first before))})))
          (should-not-contain d/phone (pr-str (journal/state "engineer")))
          (d/install! d/route (assoc d/slot :comm/allow-to []))
          (should (r/denied? host))
          (should= before (d/plans))))))

  (it "rejects groups, other handles, earlier messages, forwarding and a changed destination"
    (d/fresh
      (fn [_]
        (r/send-review!)
        (doseq [change [{:origin (assoc r/direct :chat-guid "iMessage;+;team")}
                        {:origin (assoc r/direct :handle "+12025550199")}
                        {:origin (assoc r/direct :sent-at (str (.minusSeconds d/at 10)))}
                        {:created-at (str (.minusSeconds d/at 10))}
                        {:for {:kind :crew :id "pilot"}}
                        {:parent "job"} {:crew "lookout"} {:state :finished}]]
          (let [host (r/reply! "Yes" change)]
            (should= nil (r/note host))
            (should (r/denied? host))))
        (d/install! (assoc d/route :to "+12025550188") (dissoc d/slot :comm/allow-to))
        (let [origin (assoc r/direct :chat-guid "any;-;+12025550188" :handle "+12025550188")]
          (should= nil (r/note (r/reply! "Yes" {:origin origin}))))
        (d/install! d/route d/slot)
        (should-contain "Possible reply" (r/note (r/reply! "Yes" {}))))))

  (it "never binds a timed out, expired or revised reminder"
    (d/fresh
      (fn [_]
        (registry/register-instance! "phone" (d/->Uncertain (atom 0)))
        (r/send-review!)
        (should= nil (r/note (r/reply! "Yes" {})))))
    (d/fresh
      (fn [_]
        (r/send-review!)
        (binding [reviews/*clock* (Clock/fixed (.plusSeconds d/at 86400) ZoneOffset/UTC)]
          (should= nil (r/note (r/reply! "Yes" {}))))
        (f/call! (f/open! "other" :mate)
                 {:op "revise" :id (:id (first (d/plans))) :revision 1 :decision "Hold" :wake "Wait for port"})
        (should= nil (r/note (r/reply! "Yes" {}))))))

  (it "uses the confirmed Google Chat DM space and checks explicit reply threads"
    (d/fresh
      (fn [_]
        (d/install! (assoc d/route :to "captain@example.org") {:type "gchat"})
        (registry/register-instance! "phone" (r/->Chat))
        (r/send-review!)
        (let [ask (fn [origin sender]
                    (r/reply! "Next Friday" {:origin origin :from sender :for sender}))]
          (doseq [change [{:dm? false} {:space "spaces/ANOTHER"} {:email "mate@example.org"}
                          {:thread-reply? true :thread "spaces/BRIDGE/threads/OTHER"}]]
            (should= nil (r/note (ask (merge r/chat change) r/sender))))
          (should= nil (r/note (ask r/chat (assoc r/sender :authenticated false))))
          (let [host (ask (assoc r/chat :thread-reply? true :thread "spaces/BRIDGE/threads/ABCD1234") r/sender)]
            (should-contain "Possible reply" (r/note host))
            (should= (:wake f/plan) (:wake (r/inspect! host))))))))

  (it "refuses changes to the linked goal on a bare acknowledgement, hesitation or a revoked route"
    (doseq [input ["Yes!" "OK" "Let's do it." "I'm still thinking about it." "Move the review to Friday"]]
      (d/fresh
        (fn [_]
          (r/send-review!)
          (let [host (r/reply! input {})
                _ (r/note host)
                plan (r/inspect! host)
                cmd {:op "cancel" :id (:id plan) :revision 1 :decision "Cancel"}]
            (when (= "Move the review to Friday" input)
              (d/install! d/route (assoc d/slot :comm/allow-to [])))
            (should (:isError (f/raw host cmd)))
            (should= :open (:state (first (d/plans)))))))))

  (it "blocks a mistaken change to another goal on a bare yes from an email handle"
    (d/fresh
      (fn [_]
        (let [handle "captain@example.org"]
          (d/install! (assoc d/route :to handle) (assoc d/slot :comm/allow-to [handle]))
          (r/send-review!)
          (d/plan! "Confirm harbor lighting")
          (let [other (first (filter #(= "Confirm harbor lighting" (:outcome %)) (d/plans)))
                host (r/reply! "Yes" {:origin (assoc r/direct :handle handle :chat-guid (str "iMessage;-;" handle))})
                before (d/plans)]
            (should-contain "Possible reply" (r/note host))
            (should (not= (:id other) (:id (r/inspect! host))))
            (should (:isError (f/raw host {:op "cancel" :id (:id other) :revision 1 :decision "Cancel"})))
            (should= before (d/plans)))))))

  (it "does not claim a second turn for the same review when direct reply metadata is replayed"
    (d/fresh
      (fn [_]
        (r/send-review!)
        (let [host (r/reply! "What is this about?" {})]
          (should-contain "Possible reply" (r/note host))
          (turns/update-turn! (f/store) (:request-id host) {:state :finished})
          (should= nil (r/note (r/reply! "Me again" {})))))))

  (it "selects at most one concurrent turn and does not override an explicit different topic"
    (d/fresh
      (fn [_]
        (r/send-review!)
        (d/plan! "Check harbor lights")
        (should-contain "harbor" (r/note (r/reply! "How are the harbor lights?" {})))
        (let [hosts [(r/reply! "Yes" {}) (r/reply! "Wait" {})]
              notes (mapv deref (mapv #(future (r/note %)) hosts))]
          (should= 1 (count (filter some? notes)))
          (should= 1 (count (remove r/denied? hosts)))
          (doseq [host hosts]
            (turns/update-turn! (f/store) (:request-id host) {:state :finished})
            (should (r/denied? host))))))))
