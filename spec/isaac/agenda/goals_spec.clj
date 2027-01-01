(ns isaac.agenda.goals-spec
  (:require
    [clojure.java.io :as io]
    [isaac.agenda.capture-fixture :as fixture]
    [isaac.agenda.goals :as sut]
    [isaac.agent.tool.registry :as registry]
    [isaac.agent.turn.store :as turns]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [around describe it should should= should-not-contain should-throw]]))

(def plan {:outcome "Repair beacon" :done-when ["Lamp lit"] :next-action "Inspect lamp"
           :wake "After docking" :review-at "2030-05-14T16:00:00Z"})

(defn- create! [] (sut/submit! "engineer" (assoc plan :op :create)))

(describe "Crew goal storage"
  (around [it]
    (nexus/-with-nexus {:fs (fs/mem-fs) :root "/ship"}
      (fixture/install! (fs/instance) "/ship")
      (it)))

  (it "keeps history across reads and isolates crews and their promises"
    (let [id (:id (create!))
          command {:op :link :id id :revision 1 :commitment "missing"}]
      (should (parse-uuid id))
      (should= [] (sut/list-goals "lookout"))
      (should-throw Exception (sut/submit! "engineer" command))
      (should-throw Exception (sut/submit! "lookout" (assoc plan :op :create :needs [id])))
      (should-throw Exception (sut/list-goals "../engineer"))
      (should-throw Exception (sut/submit! "engineer" (assoc plan :op :create :id "forged")))
      (let [promise (:result (fixture/call! fixture/request fixture/host))
            link (assoc command :commitment promise)
            other (:id (create!))]
        (sut/submit! "engineer" link)
        (should-throw Exception (sut/submit! "engineer" (assoc link :id other)))
        (should= [promise] (:commitments (first (sut/list-goals "engineer")))))))

  (it "refuses to confirm a failed publication and preserves the prior revision"
    (let [goal (create!)]
      (with-redefs [fs/move (constantly false)]
        (should-throw Exception (sut/submit! "engineer" {:op :revise :id (:id goal) :revision 1 :decision "Hold"})))
      (should= [goal] (sut/list-goals "engineer"))))

  (it "accepts only a running matching turn for crew creation and deduplicates retries"
    (let [tool (sut/goal-tool {})
          run (fn [args host] (registry/execute "agenda__goal" args #{"agenda__goal"} nil nil {:host-context host}))]
      (registry/register! (assoc tool :name "agenda__goal"))
      (should= false (:log-arguments? tool))
      (should (:isError (run plan fixture/host)))
      (turns/update-turn! (turns/file-store (fs/instance) "/ship") "tide-1" {:state :running :from {:kind :submit} :for nil})
      (let [result (run plan fixture/host)]
        (should (parse-uuid (:result result)))
        (should= result (run (update-keys plan name) fixture/host))
        (should-not-contain "beacon" (pr-str result))
        (should (:isError (run plan (assoc fixture/host :session-key "other"))))
        (doseq [extra [{:owner "lookout"} {:op :verify} {:needs ["other"]} {:id "invented"}]]
          (should (:isError (run (merge plan extra) fixture/host))))
        (let [goals (sut/list-goals "engineer")]
          (should= 1 (count goals))
          (should= "tide-1" (get-in goals [0 :history 0 :turn]))))))

  (it "serializes competing corrections and reloads the winner in a fresh host"
    (let [dir (java.nio.file.Files/createTempDirectory "goals" (make-array java.nio.file.attribute.FileAttribute 0))
          env {:root (str dir) :fs (fs/real-fs)}]
      (try
        (nexus/-with-nexus env
          (let [id (:id (create!))
                edits (mapv (fn [note]
                              (future
                                (try
                                  (sut/submit! "engineer" {:op :revise :id id :revision 1 :decision note})
                                  (catch Exception _ nil)))) ["Wait" "Inspect"])]
            (should= 1 (count (keep deref edits)))))
        (nexus/-with-nexus (assoc env :fs (fs/real-fs))
          (let [[saved] (sut/list-goals "engineer")]
            (should= 2 (:revision saved))
            (should= 2 (count (:history saved)))))
        (finally (doseq [f (reverse (file-seq (io/file (str dir))))] (io/delete-file f)))))))
