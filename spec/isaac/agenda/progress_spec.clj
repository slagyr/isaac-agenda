(ns isaac.agenda.progress-spec
  (:require [clojure.java.io :as io]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.handoff-fixture :as f]
            [isaac.agenda.progress :as sut]
            [isaac.agenda.progress-fixture :as p]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [around describe it should should= should-throw]]))

(describe "Continuing a handoff on an authorized host"
  (around [it]
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (f/install! "cordelia")
      (it)))

  (it "survives disk restart, rejects unrelated results and uses the current plan for a late result"
    (let [dir (java.nio.file.Files/createTempDirectory "handoff" (make-array java.nio.file.attribute.FileAttribute 0))
          {:keys [host checks sends]} (p/adapters)]
      (try
        (let [[id ticket] (nexus/-with-nexus {:fs (fs/real-fs) :root (str dir)}
                            (f/install! "cordelia")
                            (let [{:keys [id]} (f/start!)]
                              [id (:ticket (sut/advance! "engineer" id host))]))]
          (nexus/-with-nexus {:fs (fs/real-fs) :root (str dir)}
            (f/install! "cordelia")
            (f/move!)
            (f/call! f/dock (f/correct id))
            (should= [id] (sut/outstanding "engineer"))
            (let [status (f/call! f/dock {:op "show" :id id})]
              (should= "Stock" (:in-flight status))
              (should= nil (:next-action status))
              (should= false (.contains (pr-str status) ticket)))
            (should= ticket (:ticket (sut/advance! "engineer" id host)))
            (should-throw Exception (sut/complete! "engineer" id "wrong" "3" host))
            (should= :sent (sut/complete! "engineer" id ticket "7" host))
            (should= [] (sut/outstanding "engineer"))
            (should= :kept (sut/advance! "engineer" id host))
            (should= ["Stock" "Shortage"] (mapv :criterion @checks))
            (should= {"lot" "stores-A"} (:inputs (first @checks)))
            (should= [[p/route "7 passengers, 7 meals, no shortage"]] (mapv #(subvec % 0 2) @sends))))
        (finally (doseq [file (reverse (file-seq (io/file (str dir))))] (io/delete-file file))))))

  (it "reserves only one check when hosts race and invalidates an obsolete ticket"
    (let [{:keys [host checks]} (p/adapters)
          {:keys [id]} (f/start!)
          [a b] (mapv deref (mapv (fn [_] (future (sut/advance! "engineer" id host))) (range 2)))]
      (should (seq (:ticket a)))
      (should= a b)
      (should= 1 (count @checks))
      (f/call! f/bridge (assoc (f/correct id) :input "lot" :value "stores-B"))
      (should= nil (:in-flight (f/call! f/bridge {:op "show" :id id})))
      (should-throw Exception (sut/complete! "engineer" id (:ticket a) "7" host))
      (should (not= (:ticket a) (:ticket (sut/advance! "engineer" id host))))
      (should= 2 (count @checks))))

  (it "cannot save an obsolete report when the owner corrects the plan during review"
    (let [{:keys [host checks sends]} (p/adapters)
          {:keys [id]} (f/start!)
          correcting (assoc host :review! (fn [_] (f/call! f/bridge (f/correct id)) "Stale report"))
          ticket (:ticket (sut/advance! "engineer" id host))]
      (should-throw Exception (sut/complete! "engineer" id ticket "7" correcting))
      (should= [] @sends)
      (should= ["Stock"] (keys (:evidence (first (goals/list-goals "engineer")))))
      (should= :sent (sut/advance! "engineer" id host))
      (should= ["Stock" "Shortage" "Shortage"] (mapv :criterion @checks))
      (should= "7 passengers, 7 meals, no shortage" (second (first @sends)))))

  (it "checks authorization again at delivery and refuses to repeat an ambiguous attempt"
    (let [{:keys [host sends]} (p/adapters)
          {:keys [id]} (f/start!)
          ticket (:ticket (sut/advance! "engineer" id host))
          allowed (atom true)
          revoked (assoc host :allowed? (fn [_] @allowed)
                              :review! (fn [_] (reset! allowed false) "Private report"))
          uncertain (assoc host :send! (fn [& args] (swap! sends conj args) (throw (ex-info "Timeout" {}))))]
      (should-throw Exception (sut/complete! "engineer" id ticket "7" revoked))
      (should= [] @sends)
      (should= :unknown (sut/advance! "engineer" id uncertain))
      (should= :unknown (sut/advance! "engineer" id host))
      (should= 1 (count @sends))))

  (it "rechecks the route on retry without running checks again"
    (let [{:keys [host checks sends]} (p/adapters)
          {:keys [id]} (f/start!)
          ticket (:ticket (sut/advance! "engineer" id host))
          unsent (assoc host :send! (constantly :retry))]
      (should= :retry (sut/complete! "engineer" id ticket "7" unsent))
      (should-throw Exception (sut/advance! "engineer" id (assoc host :allowed? (constantly false))))
      (should= [] @sends)
      (should= 2 (count @checks))
      (should= :sent (sut/advance! "engineer" id host))
      (should= 1 (count @sends))))

  (it "blocks paused, cancelled and owner-reassigned work"
    (let [{:keys [host checks]} (p/adapters)
          {:keys [id]} (f/start!)
          edit #(f/call! f/bridge {:id id :op %1 :revision %2 :decision "Hold work"})]
      (edit "pause" 1)
      (should= :paused (sut/advance! "engineer" id host))
      (edit "cancel" 2)
      (should= :cancelled (sut/advance! "engineer" id host))
      (f/install! "other")
      (should-throw Exception (sut/advance! "engineer" id host))
      (should= [] @checks))))
