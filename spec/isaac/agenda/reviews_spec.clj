(ns isaac.agenda.reviews-spec
  (:require [isaac.agenda.awareness :as awareness]
            [isaac.agenda.journal :as journal]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agenda.wakes :as wakes]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [around describe it should= should-contain should-not-contain]]))

(def enabled {:crew-goals true :goal-awareness true :goal-reviews {:lido true}})
(def early "2000-01-01T00:00:00Z")
(def later "2000-01-02T00:00:00Z")
(def distant "2200-01-01T00:00:00Z")

(defn- plan! [outcome at]
  (f/create! (f/open! (str (random-uuid)) :mate) (assoc f/plan :outcome outcome :review-at at)))

(defn- request! [message]
  (let [id (str (random-uuid))
        host (f/open! id :captain)]
    (turns/update-turn! (f/store) id {:input message})
    (assoc (select-keys host [:session-key :request-id]) :crew "engineer")))

(defn- greeting [] (awareness/note (request! "Hello")))

(describe "Opportunistic reviews"
  (around [it]
    (f/fresh (fs/mem-fs) (fn [] (f/configure! enabled) (it))))

  (it "prefers the earliest due instant, replays only the same offer and ignores oversized and future plans"
    (plan! "Faraway" distant)
    (plan! "Later" later)
    (plan! "Earlier" early)
    (plan! (apply str (repeat 600 "a")) "1999-12-31T23:59:59Z")
    (let [req (request! "Hello")
          result (awareness/note req)]
      (should-contain "Earlier" result)
      (should-not-contain "Later" result)
      (should= result (awareness/note req))
      (should-contain "Later" (greeting))
      (should= nil (greeting))))

  (it "keeps a relevant topic first and preserves later reminders"
    (plan! "Inspect beacon" early)
    (plan! "Check radios" distant)
    (plan! "Check inventory" later)
    (let [topic (awareness/note (request! "How are the radios?"))]
      (should-contain "Check radios" topic)
      (should-not-contain "beacon" topic))
    (should-contain "Review due" (awareness/note (request! "Inventory?")))
    (should-contain "Inspect beacon" (greeting))
    (should= nil (greeting)))

  (it "requires all settings, a nonempty direct input and an explicitly enabled surface"
    (plan! "Study charts" early)
    (doseq [settings [(dissoc enabled :crew-goals) (dissoc enabled :goal-awareness)
                      (dissoc enabled :goal-reviews) (assoc enabled :lido-owner "captain")
                      (assoc enabled :goal-reviews {:cli true :lido false})]]
      (f/configure! settings)
      (should= nil (greeting)))
    (f/configure! enabled)
    (should= nil (awareness/note (request! "  ")))
    (doseq [change [{:parent "task"} {:from {:kind :crew :id "pilot"}} {:origin {:kind :timer}}
                    {:origin {:kind :cli}} {:state :finished}]]
      (let [req (request! "Hello")]
        (turns/update-turn! (f/store) (:request-id req) change)
        (should= nil (awareness/note req))))
    (should= {} (journal/state "engineer"))
    (should-contain "Study charts" (greeting)))

  (it "honors a current registered review and ignores stale registrations, paused and closed plans"
    (let [id (plan! "Inspect the beacon" early)
          host (f/open! "bridge" :mate)
          change #(f/call! host (merge {:op %1 :id id :revision %2 :decision "Agreed"} %3))]
      (wakes/register! "engineer" {:id id :revision 1 :source :clock :at early :review-at distant}
                       {:sources #{:clock}})
      (should= nil (greeting))
      (change "pause" 1 {})
      (should= nil (greeting))
      (change "resume" 2 {})
      (should-contain "Inspect the beacon" (greeting))
      (change "revise" 3 {:wake "Wait for instructions" :review-at "1999-12-31T19:00:00-05:00"})
      (should= nil (greeting))
      (change "revise" 4 {:review-at later})
      (should-contain "Wait for instructions" (greeting))
      (change "revise" 5 {:review-at "2001-01-01T00:00:00Z"})
      (change "cancel" 6 {})
      (should= nil (greeting))))

  (it "only offers on CLI when configured and keeps unrelated group turns silent"
    (f/configure! (assoc enabled :goal-reviews {:cli true}))
    (plan! "Inspect sails" early)
    (let [ask (fn [source]
                (let [req (request! "Hello")]
                  (turns/update-turn! (f/store) (:request-id req) {:origin {:kind source}})
                  (awareness/note req)))]
      (should= nil (ask :lido))
      (should= nil (ask :discord))
      (should-contain "Inspect sails" (ask :cli))
      (should= nil (ask :cli))))

  (it "does not spend an offer on an ambiguous topic or a forwarded turn"
    (plan! "Check harbor lights" early)
    (plan! "Check harbor charts" later)
    (let [req (request! "Hello")]
      (turns/update-turn! (f/store) (:request-id req) {:for {:kind :crew :id "pilot"}})
      (should= nil (awareness/note req)))
    (should= nil (awareness/note (request! "Harbor?")))
    (should= {} (journal/state "engineer"))
    (should-contain "Check harbor lights" (greeting)))

  (it "allows one of two concurrent turns to offer the same review"
    (plan! "Review charts" early)
    (let [requests [(request! "Good day") (request! "Hello")]
          results (mapv deref (mapv #(future (awareness/note %)) requests))]
      (should= 1 (count (filter some? results)))
      (should= 1 (count (journal/state "engineer"))))))
