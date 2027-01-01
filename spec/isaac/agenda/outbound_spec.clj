(ns isaac.agenda.outbound-spec
  (:require [isaac.agenda.journal :as journal]
            [isaac.agenda.outbound :as sut]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agenda.outbound-fixture :as fixture]
            [isaac.agenda.reviews :as reviews]
            [isaac.agent.comm.registry :as registry]
            [speclj.core :refer [describe it should= should-contain should-not-contain]]))

(defn- tick! [now]
  (sut/check! "engineer" (constantly now)))

(describe "Direct review reminders"
  (it "sends only to the configured destination, shares the offer with Lido and leaves the plan alone"
    (fixture/fresh
      (fn [events]
        (let [before (fixture/plans)]
          (tick! (.minusMillis fixture/at 1))
          (should= [] @events)
          (tick! fixture/at)
          (tick! (.plusSeconds fixture/at 90000))
          (should= 1 (count @events))
          (let [record (:record (first @events))]
            (should= fixture/phone (:imessage/target record))
            (should-contain "review" (:content record))
            (doseq [secret ["lighthouse" "Wait for" "Count the boats" (:id (first before))]]
              (should-not-contain secret (pr-str record))))
          (should= before (fixture/plans))
          (should= :sent (:delivery (first (reviews/outstanding "engineer"))))
          (should= nil (reviews/offer! "engineer" "fresh" before))))))

  (it "leaves a blocked review available for another surface"
    (fixture/fresh
      (fn [events]
        (doseq [[route slot] [[(dissoc fixture/route :enabled) fixture/slot]
                              [(assoc fixture/route :to "channel") (dissoc fixture/slot :comm/allow-to)]
                              [fixture/route (assoc fixture/slot :crew "lookout")]
                              [fixture/route (assoc fixture/slot :type "discord")]
                              [fixture/route (assoc fixture/slot :comm/allow-to [])]
                              [fixture/route nil]]]
          (fixture/install! route slot)
          (tick! fixture/at))
        (fixture/install! fixture/route fixture/slot)
        (registry/deregister-instance! "phone")
        (tick! fixture/at)
        (should= [] @events)
        (should= {} (journal/state "engineer"))
        (should-contain "Review due" (reviews/offer! "engineer" "first" (fixture/plans))))))

  (it "requires one allowed email handle for an iMessage reminder"
    (fixture/fresh
      (fn [events]
        (doseq [handle ["crew@example.org,pilot@example.org" "deck@example.org\n" "spaces/CREW" "a@b@c.net"]]
          (fixture/install! (assoc fixture/route :to handle) (assoc fixture/slot :comm/allow-to [handle]))
          (tick! fixture/at))
        (let [route (assoc fixture/route :to "mate@example.org")]
          (fixture/install! route fixture/slot)
          (tick! fixture/at)
          (should= [] @events)
          (should= {} (journal/state "engineer"))
          (fixture/install! route (assoc fixture/slot :comm/allow-to [(:to route)]))
          (tick! fixture/at)
          (should= [(:to route)] (mapv #(get-in % [:record :imessage/target]) @events))))))

  (it "sends to a direct Google Chat email only and includes the outcome only by opt-in"
    (fixture/fresh
      (fn [events]
        (let [channel {:type "gchat"}]
          (fixture/install! (assoc fixture/route :to "spaces/CREW") channel)
          (tick! fixture/at)
          (should= [] @events)
          (fixture/install! (assoc fixture/route :to "captain@example.org" :include-outcome true) channel)
          (tick! fixture/at)
          (let [record (:record (first @events))]
            (should= "captain@example.org" (:gchat/to record))
            (should-contain "Inspect secret lighthouse keys" (:content record))
            (should-not-contain "Wait for" (:content record)))))))

  (it "does not send an offered, cancelled or paused review"
    (fixture/fresh
      (fn [events]
        (reviews/offer! "engineer" "first" (fixture/plans))
        (doseq [op ["cancel" "pause"]]
          (let [id (fixture/plan! op)]
            (f/call! (f/open! op :mate) {:op op :id id :revision 1 :decision "Hold"})))
        (tick! fixture/at)
        (should= [] @events))))

  (it "serializes competing attempts and caps the crew at one outbound review in 24 hours"
    (fixture/fresh
      (fn [events]
        (fixture/plan! "Check engine")
        (let [a (future (tick! fixture/at)) b (future (tick! fixture/at))]
          @a @b)
        (tick! (.plusSeconds fixture/at 86399))
        (should= 1 (count @events))
        (tick! (.plusSeconds fixture/at 86400))
        (should= 2 (count @events)))))

  (it "rejects conflicting destinations and changes between reservation and dispatch"
    (fixture/fresh
      (fn [events]
        (should= {"engineer" nil}
                 (sut/routes {:review-delivery {"engineer" fixture/route
                                                :engineer (assoc fixture/route :to "+12025550188")}}))
        (let [calls (atom 0)]
          (sut/check! "engineer"
                      (fn []
                        (when (= 2 (swap! calls inc))
                          (fixture/install! fixture/route (assoc fixture/slot :comm/allow-to [])))
                        fixture/at)))
        (should= [] @events)
        (should= nil (:offered-at (first (reviews/outstanding "engineer"))))
        (fixture/install! fixture/route fixture/slot)
        (tick! fixture/at)
        (should= 1 (count @events)))))

  (it "keeps a disabled crew and a named Lido restriction out of direct delivery"
    (fixture/fresh
      (fn [events]
        (doseq [settings [{} {:crew-goals false} {:crew-goals true :lido-owner "mate"}]]
          (f/configure! settings)
          (fixture/install! fixture/route fixture/slot)
          (tick! fixture/at))
        (should= [] @events)
        (should= {} (journal/state "engineer")))))

  (it "records uncertainty before dispatch and never repeats a lost response"
    (fixture/fresh
      (fn [_]
        (let [attempts (atom 0)]
          (registry/register-instance! "phone" (fixture/->Uncertain attempts))
          (tick! fixture/at)
          (tick! (.plusSeconds fixture/at 86401))
          (should= 1 @attempts)
          (should= :unknown (:delivery (first (reviews/outstanding "engineer"))))
          (should-not-contain fixture/phone (pr-str (journal/state "engineer"))))))))
