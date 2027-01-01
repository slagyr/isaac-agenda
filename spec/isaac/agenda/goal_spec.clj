(ns isaac.agenda.goal-spec
  (:require
    [isaac.agenda.goal :as sut]
    [speclj.core :refer [describe it should= should-throw]]))

(def departure
  {:op :create :id "departure" :outcome "Save a checked handoff"
   :done-when ["Stock counted" "Shortage checked"]
   :inputs {"stock" "lot A" "passengers" "8"}
   :next-action "Count meals" :wake "When the store opens" :review-at "2030-05-14T16:00:00Z"})

(def count-proof {:op :evidence :id "departure" :revision 1 :criterion "Stock counted"
                  :uses ["stock"] :finding "Seven meals"})
(def shortage {:op :evidence :id "departure" :revision 1 :criterion "Shortage checked"
               :uses ["passengers" "stock"] :finding "One short"})
(def correction {:op :revise :id "departure" :revision 1 :decision "One passenger cancelled"
                 :inputs {"stock" "lot A" "passengers" "7"} :next-action "Recalculate shortage"})

(defn- apply-events [& commands]
  (reduce sut/advance {} commands))

(describe "Private goal transitions"
  (it "requires a plan, a zoned review time and distinct completion criteria"
    (doseq [change [{:outcome ""} {:wake nil} {:done-when []} {:done-when ["a" "a"]}
                    {:review-at "2030-05-14"} {:next-action " "} {:authority "deploy"}
                    {:budget 1000} {:inputs {"x" 3}} {:owner "other"}]]
      (should-throw Exception (apply-events (merge departure change))))
    (should-throw Exception (apply-events (dissoc departure :wake)))
    (should-throw Exception (apply-events departure departure)))

  (it "can use a late count but rejects a late calculation and a stale correction"
    (let [goals (apply-events departure correction count-proof)
          goal (get goals "departure")]
      (should= 2 (:revision goal))
      (should= 1 (get-in goal [:evidence "Stock counted" :revision]))
      (should= "Recalculate shortage" (:next-action goal))
      (should-throw Exception (sut/advance goals shortage))
      (should-throw Exception (sut/advance goals correction))
      (should-throw Exception (sut/advance goals (assoc count-proof :revision 3)))))

  (it "will not resurrect obsolete findings when an input changes back"
    (let [undo (assoc correction :revision 2 :inputs (:inputs departure))
          goals (apply-events departure count-proof shortage correction undo)]
      (should= ["Stock counted"] (keys (get-in goals ["departure" :evidence])))
      (should-throw Exception (sut/advance goals shortage))))

  (it "requires real inputs and current evidence for every criterion"
    (doseq [change [{:uses []} {:uses ["missing"]} {:criterion "invented"} {:finding " "}]]
      (should-throw Exception (apply-events departure (merge count-proof change))))
    (let [goals (apply-events departure count-proof shortage
                              (assoc correction :done-when ["Confirmed"]))]
      (should= {} (get-in goals ["departure" :evidence]))
      (should-throw Exception (sut/advance goals (assoc shortage :criterion "Confirmed")))))

  (it "rejects self, indirect and nonexistent prerequisites"
    (let [goals (apply-events departure
                             (assoc departure :id "handoff" :needs ["departure"])
                             (assoc departure :id "release" :needs ["handoff"]))]
      (doseq [other ["departure" "missing" "release"]]
        (should-throw Exception (sut/advance goals (assoc correction :needs [other]))))))

  (it "does not let a correction or later finding overwrite a verified goal"
    (let [done (apply-events departure count-proof shortage {:op :verify :id "departure" :revision 1})]
      (should= :verified (get-in done ["departure" :state]))
      (should-throw Exception (sut/advance done correction))
      (should-throw Exception (sut/advance done shortage))))

  (it "freezes the linked handoff, required input coverage and verified report"
    (let [open (assoc departure :handoff {:commitment "report"
                                         :route {:contact "captain" :handle "users/1" :space "spaces/1"}
                                         :uses {"Stock counted" ["stock"]
                                                "Shortage checked" ["stock" "passengers"]}})
          goals (apply-events open count-proof)
          verify {:op :verify :id "departure" :revision 1}]
      (should= ["report"] (get-in goals ["departure" :commitments]))
      (should-throw Exception (sut/advance goals (assoc open :id "other")))
      (should-throw Exception (sut/advance goals (assoc shortage :uses ["stock"])))
      (should-throw Exception (sut/advance goals (assoc correction :done-when ["Only stock"])))
      (should-throw Exception (sut/advance goals (assoc correction :inputs {"stock" "lot A"})))
      (should-throw Exception (sut/advance goals (assoc verify :report "Premature")))
      (should-throw Exception (sut/advance (sut/advance goals shortage) verify))
      (should= "One short" (get-in (apply-events open count-proof shortage (assoc verify :report "One short"))
                                    ["departure" :report]))))

  (it "pauses, resumes and cancels a specific revision without losing evidence"
    (let [change (fn [op revision] {:op op :id "departure" :revision revision :decision "Captain requested it"})
          paused (apply-events departure count-proof (change :pause 1))
          resumed (sut/advance paused (change :resume 2))
          cancelled (sut/advance resumed (change :cancel 3))]
      (should= :paused (get-in paused ["departure" :state]))
      (should-throw Exception (sut/advance paused correction))
      (should-throw Exception (sut/advance paused (change :resume 1)))
      (should= :open (get-in resumed ["departure" :state]))
      (should= "Seven meals" (get-in resumed ["departure" :evidence "Stock counted" :finding]))
      (should= :cancelled (get-in cancelled ["departure" :state]))
      (should-throw Exception (sut/advance cancelled (change :resume 4))))))
