(ns isaac.agenda.event-spec
  (:require [isaac.agenda.commitments :as c]
            [isaac.agenda.event-fixture :as e]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.reminders :as reminders]
            [isaac.agenda.wakes :as wakes]
            [isaac.agenda.outbound-fixture :as d]
            [isaac.agenda.reminder-fixture :as t]
            [isaac.agenda.reply-fixture :as r]
            [isaac.agent.comm.registry :as registry]
            [speclj.core :refer [describe it should should=]]))

(describe "Reminders on observable events"
  (it "accepts only configured jobs and never lets a tool, clock or unrelated signal fire the event"
    (e/fresh
      (fn [events]
        (let [host (t/host)
              saved (t/call! host e/job)]
          (should= [{:event "job-finished" :match "launch-42" :label "Launch job 42 finishes"}] (e/events))
          (should= saved (t/call! host e/job))
          (should= [saved] (:reminders (t/call! (t/host) {:op "list"})))
          (doseq [bad [{:event "unknown"} {:match "missing"} {:op "signal"} {:at (str t/noon)}
                       {:revision 1} {:to "person@example.org"} {:useful-until (str d/at)}]]
            (should (:isError (t/raw host (merge e/job bad)))))
          (should (:isError (t/raw (r/reply! "Which jobs?" {:origin (assoc r/direct :chat-guid "group")}) {:op "events"})))
          (should= 1 (e/signal! "another"))
          (t/tick! t/one)
          (should= [] @events)
          (should= 0 (e/signal! "launch-42"))
          (should= 0 (e/signal! "launch-42"))
          (should= [] (e/events))
          (should (:isError (t/raw (t/host) e/job)))
          (should= [] @events)
          (t/tick! t/one)
          (t/tick! t/one)
          (should= ["Reminder: Check the launch result"] (mapv #(get-in % [:record :content]) @events))))))

  (it "keeps timed delivery independent and suppresses expired, revoked and redirected subscriptions"
    (e/fresh
      (fn [events]
        (let [a (t/call! (t/host) (assoc e/job :useful-until (str t/noon)))
              b (t/call! (t/host) e/job)]
          (t/call! (t/host) t/request)
          (should= 3 (count (:reminders (t/call! (t/host) {:op "list"}))))
          (should (:isError (t/raw (t/host) {:op "reschedule" :at (str t/noon) :id (:id b) :revision 1})))
          (t/tick! t/noon)
          (should= :expired (:state (c/find! "engineer" (:id a))))
          (should= 1 (count @events))
          (should= 0 (e/signal! "launch-42"))
          (t/install! d/route d/slot)
          (t/tick! t/one)
          (t/install! (assoc e/route :to "+12025550199") (dissoc d/slot :comm/allow-to))
          (t/tick! t/one)
          (should= 1 (count @events))
          (t/install! e/route d/slot)
          (t/tick! t/one)
          (should= 2 (count @events))))))

  (it "requires a standalone goal from this requester and its current plan"
    (e/fresh
      (fn [events]
        (let [other (d/plan! "Private voyage") id (e/goal!)]
          (should= [id] (mapv :match (filter #(= "goal-verified" (:event %)) (e/events))))
          (should (:isError (t/raw (t/host) (e/watch other))))
          (should (:isError (t/raw (t/host) (assoc (e/watch id) :revision 2))))
          (let [saved (t/call! (t/host) (e/watch id))]
            (goals/submit! "engineer" {:op :revise :id id :revision 1 :decision "Different job" :outcome "Count spares"})
            (e/evidence! id 2)
            (e/verify! id 2)
            (t/tick! t/noon)
            (should= :missed (:state (c/find! "engineer" (:id saved))))
            (should= [] @events))))))

  (it "keeps a timed reminder route from enabling event access"
    (t/fresh
      (fn [_]
        (should= [] (e/events))
        (should (:isError (t/raw (t/host) e/job)))
        (should (:isError (t/raw (t/host) (e/watch (e/goal!))))))))

  (it "rejects a job that finished before anyone subscribed, even after a restart of the tool"
    (e/fresh
      (fn [events]
        (should= 0 (e/signal! "launch-42"))
        (e/install!)
        (should= [] (e/events))
        (should (:isError (t/raw (t/host) e/job)))
        (should= [] (:reminders (t/call! (t/host) {:op "list"})))
        (should= [] @events))))

  (it "does not confuse a paused or cancelled goal with a verified one"
    (e/fresh
      (fn [events]
        (let [id (e/goal!)
              reminder (t/call! (t/host) (e/watch id))]
          (goals/submit! "engineer" {:op :pause :id id :revision 1 :decision "Hold"})
          (t/tick! t/noon)
          (should= :open (:state (c/find! "engineer" (:id reminder))))
          (goals/submit! "engineer" {:op :cancel :id id :revision 2 :decision "No longer needed"})
          (t/tick! t/one)
          (should= :missed (:state (c/find! "engineer" (:id reminder))))
          (should= [] @events)))))

  (it "allows a moved review date and checks current goal authorization before delivery"
    (e/fresh
      (fn [events]
        (let [id (e/goal!)]
          (t/call! (t/host) (e/watch id))
          (goals/submit! "engineer" {:op :revise :id id :revision 1 :decision "Delay" :review-at (str t/one)})
          (e/evidence! id 2)
          (e/verify! id 2)
          (t/install! (dissoc e/route :goal-events) d/slot)
          (t/tick! t/noon)
          (should= [] @events)
          (t/install! e/route d/slot)
          (let [a (future (reminders/check! "engineer" (constantly t/one)))
                b (future (reminders/check! "engineer" (constantly t/one)))] @a @b)
          (should= 1 (count @events))))))

  (it "does not claim waiting jobs on each scheduler tick"
    (e/fresh
      (fn [events]
        (t/call! (t/host) e/job)
        (let [attempts (atom 0)]
          (with-redefs [wakes/send! (fn [& _] (swap! attempts inc))]
            (t/tick! t/noon))
          (should= 0 @attempts))
        (should= [] @events))))

  (it "leaves a lost delivery awaiting inspection even after duplicate signals"
    (e/fresh
      (fn [_]
        (let [calls (atom 0)]
          (t/call! (t/host) e/job)
          (registry/register-instance! "phone" (d/->Uncertain calls))
          (dotimes [_ 2]
            (should= 0 (e/signal! "launch-42"))
            (t/tick! t/noon))
          (should= 1 @calls)
          (should= :unknown (get-in (t/call! (t/host) {:op "list"}) [:reminders 0 :delivery])))))))
