(ns isaac.agenda.reminder-spec
  (:require [isaac.agenda.capture :as capture]
            [isaac.agenda.commitments :as c]
            [isaac.agenda.journal :as j]
            [isaac.agenda.reminders :as reminders]
            [isaac.agenda.outbound-fixture :as d]
            [isaac.agenda.reminder-fixture :as t]
            [isaac.agenda.reply-fixture :as r]
            [isaac.agent.comm.registry :as registry]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [describe it should should=]]))

(describe "One-time reminders"
  (it "creates one commitment on retry and sends once on competing ticks"
    (t/fresh
      (fn [events]
        (let [host (t/host)
              result (t/call! host t/request)
              id (:id result)]
          (should= :open (:state result))
          (should= (str t/noon) (:trigger-at result))
          (should= result (t/call! host t/request))
          (should= [id] (mapv :id (capture/open-promises (fs/instance) "/ship" "engineer")))
          (should= [result] (:reminders (t/call! (t/host) {:op "list"})))
          (t/tick! (.minusMillis t/noon 1))
          (should= [] @events)
          (let [a (future (reminders/check! "engineer" (constantly t/noon))) b (future (reminders/check! "engineer" (constantly t/noon)))] @a @b)
          (should= 1 (count @events))
          (should= :kept (:state (c/find! "engineer" id)))
          (should= [:open :kept] (mapv :state (c/history "engineer" id)))
          (should= [] (:reminders (t/call! (t/host) {:op "list"})))))))

  (it "rejects vague times, invalid expiry, extra destinations and wrong conversations"
    (t/fresh
      (fn [events]
        (let [host (t/host)]
          (doseq [args [(dissoc t/request :at) (assoc t/request :what " ")
                        (assoc t/request :at "tomorrow") (assoc t/request :at (str d/at))
                        (assoc t/request :at "2030-05-14T12:00:00")
                        (assoc t/request :to "mate@example.org")
                        (assoc t/request :useful-until (str t/noon))]]
            (should (:isError (t/raw host args))))
          (doseq [change [{:origin (assoc r/direct :handle "+12025550188")}
                          {:origin (assoc r/direct :chat-guid "iMessage;+;team")}
                          {:origin {:kind :lido}} {:parent "job"} {:state :finished}
                          {:for {:kind :crew :id "mate"}} {:crew "lookout"}]]
            (should (:isError (t/raw (r/reply! "Keys" change) t/request))))
          (should (:isError (t/raw (assoc host :session-key "wrong") t/request)))
          (should= [] (:reminders (t/call! host {:op "list"})))
          (d/install! d/route d/slot)
          (should (:isError (t/raw host t/request)))
          (should= [] @events)))))

  (it "restricts changes by revision and never redirects a reminder after a configuration change"
    (t/fresh
      (fn [events]
        (let [id (:id (t/call! (t/host) t/request))
              edit {:op "reschedule" :id id :revision 1 :at (str t/one)}
              other "+12025550188"]
          (should= 2 (:revision (t/call! (t/host) edit)))
          (should (:isError (t/raw (t/host) edit)))
          (should (:isError (t/raw (t/host) {:op "cancel" :id id :revision 1})))
          (t/install! (assoc d/route :to other) (assoc d/slot :comm/allow-to [other]))
          (let [host (r/reply! "Keys" {:origin (assoc r/direct :handle other :chat-guid (str "any;-;" other))})]
            (should= [] (:reminders (t/call! host {:op "list"})))
            (should (:isError (t/raw host {:op "cancel" :id id :revision 2}))))
          (t/tick! t/one)
          (t/install! d/route (assoc d/slot :comm/allow-to []))
          (t/tick! t/one)
          (should= [] @events)
          (t/install! d/route d/slot)
          (t/tick! (.plusSeconds t/one 30))
          (should= 1 (count @events))))))

  (it "never retries an uncertain attempt or lets an edit obscure it"
    (t/fresh
      (fn [_]
        (let [id (:id (t/call! (t/host) t/request))
              calls (atom 0)]
          (registry/register-instance! "phone" (d/->Uncertain calls))
          (t/tick! t/noon)
          (t/tick! t/one)
          (should= 1 @calls)
          (should= :unknown (get-in (t/call! (t/host) {:op "list"}) [:reminders 0 :delivery]))
          (should= :unknown (:delivery (first (capture/open-promises (fs/instance) "/ship" "engineer"))))
          (should (:isError (t/raw (t/host) {:op "cancel" :id id :revision 1})))))))

  (it "keeps the original expiry when the due time moves and rejects conflicting same-turn retries"
    (t/fresh
      (fn [events]
        (let [host (t/host)
              id (:id (t/call! host (assoc t/request :useful-until (str t/one))))
              edit {:op "reschedule" :id id :revision 1 :at (str (.plusSeconds t/noon 600))}]
          (should (:isError (t/raw host t/request)))
          (should (:isError (t/raw (t/host) (assoc edit :at (str t/one)))))
          (should= (str t/one) (:useful-until (t/call! (t/host) edit)))
          (t/tick! t/one)
          (should= :expired (:state (c/find! "engineer" id)))
          (should= [] @events)))))

  (it "checks the comm policy again after claiming a delivery"
    (t/fresh
      (fn [events]
        (let [id (:id (t/call! (t/host) t/request))
              clock (fn []
                      (when (= :started (get-in (j/state "engineer") [[:delivery id] :state]))
                        (t/install! d/route (assoc d/slot :comm/allow-to [])))
                      t/noon)]
          (reminders/check! "engineer" clock)
          (should= [] @events)
          (should= :open (:state (c/find! "engineer" id)))))))

  (it "needs a matching authenticated Google Chat DM"
    (t/fresh
      (fn [events]
        (let [address "captain@example.org" sender (assoc r/sender :email address)
              ask (fn [from origin] (r/reply! "Remind me" {:origin origin :from from :for from}))]
          (t/install! (assoc d/route :to address) {:type "gchat"})
          (doseq [context [(ask (assoc sender :authenticated false) r/chat)
                           (ask r/sender r/chat) (ask sender (assoc r/chat :dm? false))
                           (ask sender (assoc r/chat :email "other@example.org"))]]
            (should (:isError (t/raw context t/request))))
          (t/call! (ask sender r/chat) t/request)
          (t/tick! t/noon)
          (should= [address] (mapv #(get-in % [:record :gchat/to]) @events)))))))
