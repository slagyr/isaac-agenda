(ns isaac.agenda.awareness-spec
  (:require [isaac.agenda.awareness :as sut]
            [isaac.agenda.capture-fixture :as capture]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.manage-fixture :as f]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [around describe it should= should-contain should-not-contain]]))

(def enabled {:crew-goals true :goal-awareness true})

(defn- direct! []
  (let [host (f/unidentified! "radio")]
    (turns/update-turn! (f/store) "radio" {:origin {:kind :cli}})
    host))

(defn- note [host input]
  (turns/update-turn! (f/store) (:request-id host) {:input input})
  (sut/note
    (assoc (select-keys host [:request-id :session-key]) :crew (:caller-crew host))))

(describe "Relevant crew goals"
  (around [it]
    (f/fresh (fs/mem-fs) (fn [] (f/configure! enabled) (it))))

  (it "prefers the most matching outcome, normalizes case and plurals, and preserves the wait"
    (let [host (direct!)
          _ (f/create! host (assoc f/plan :outcome "Inspect the harbor"))
          id (f/create! host (assoc f/plan :outcome "Review the harbor charts"))
          _ (f/create! host (assoc f/plan :outcome "Check harbor lights"))
          result (note host "Which HARBOR chart is current?")]
      (should-contain "Review the harbor charts" result)
      (should-contain (:wake f/plan) result)
      (doseq [secret [id "Inspect the harbor" "lights" "Count the boats" "Gaps listed" "radio"]]
        (should-not-contain secret result))
      (doseq [irrelevant ["What are we working on?" "Review my plans" "Who is on duty?" "" nil]]
        (should= nil (note host irrelevant)))))

  (it "omits ambiguous, paused, closed and overly long plans"
    (let [host (direct!)
          a (f/create! host f/plan)
          b (f/create! host (assoc f/plan :outcome "Count the lifeboats"))
          change #(f/call! host {:op %1 :id %2 :revision 1 :decision "Hold"})]
      (should= nil (note host "lifeboat"))
      (change "pause" a)
      (should-contain "Count the lifeboats" (note host "lifeboats"))
      (change "cancel" b)
      (should= nil (note host "lifeboats"))
      (f/create! host (assoc f/plan :outcome "Study weather" :wake (apply str (repeat 800 "a"))))
      (should= nil (note host "weather"))))

  (it "excludes local and dependent plans, findings and newly linked promises"
    (let [host (f/open! "bridge" :mate)
          create (assoc f/plan :op :create)
          local (:id (goals/submit! "engineer" create))]
      (doseq [extra [{:inputs {"boat" "1"}} {:needs [local]}]]
        (goals/submit! "engineer" (merge create extra) host))
      (should= nil (note host "lifeboats"))
      (let [id (f/create! host f/plan)]
        (f/call! host {:op "evidence" :id id :revision 1 :criterion "Boats counted" :finding "Missing oars"})
        (let [text (note host "lifeboats")]
          (should-contain (:outcome f/plan) text)
          (should-not-contain "Missing oars" text))
        (capture/install! (fs/instance) "/ship")
        (goals/submit! "engineer" {:op :link :id id :revision 1
                                   :commitment (:result (capture/call! capture/request capture/host))})
        (should= nil (note host "lifeboats")))))

  (it "requires explicit crew settings and current direct turn attribution"
    (let [host (direct!)]
      (f/create! host f/plan)
      (doseq [settings [{} {:crew-goals true} {:goal-awareness true} (assoc enabled :lido-owner "captain")]]
        (f/configure! settings)
        (should= nil (note host "lifeboats")))
      (f/configure! enabled)
      (should= nil (note (assoc host :session-key "other") "lifeboats"))
      (should= nil (note (assoc host :caller-crew "lookout") "lifeboats"))
      (let [store (f/store) turn (turns/read-turn store "radio")]
        (doseq [change [{:state :finished} {:from {:kind :crew :id "pilot"}}
                        {:origin {:kind :timer}} {:origin {:kind :exec}} {:origin {:kind :cli :parent "task"}} {:origin {:kind :unknown}}]]
          (turns/swap-turn! store "radio" (constantly (merge turn change)))
          (should= nil (note host "lifeboats")))))))
