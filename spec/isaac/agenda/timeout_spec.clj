(ns isaac.agenda.timeout-spec
  (:require [clojure.string :as str]
            [isaac.agenda.investigation-fixture :as f]
            [isaac.agenda.investigations :as sut]
            [isaac.agenda.journal :as j]
            [isaac.agenda.timeout-fixture :as t]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [describe it should should= should-contain should-not-contain]]))

(describe "Execution timeout source"
  (it "admits the newest complete registry timeout and stores no untrusted text"
    (f/fresh
      (fn [id calls]
        (t/install! id t/grant)
        (t/log! (str t/private-line t/recent (t/line (.minusSeconds f/at 10000) 15000)
                     (str/replace (t/line f/at 20) "exec__run" "another_tool")
                     (str/replace (t/line f/at 25) ":line 451" ":line 451, :secret \"sensitive\"")
                     (t/line (.plusSeconds f/at 1) 30)
                     (str/trim (t/line f/at 45))))
        (f/tick!)
        (let [[row :as rows] (f/results)]
          (should= 1 (count rows))
          (should= [:review :timeout 95000 0] (mapv row [:state :category :timeout-ms :spent]))
          (should= (str (.minusSeconds f/at 9000)) (:observed-at row))
          (should-contain "95000 ms" (first (:findings row)))
          (let [[goal] (f/command ["goals" "engineer"] "")]
            (should= :verified (:state goal))
            (should= (str "Assess the host execution timeout at " (:observed-at row)) (:outcome goal)))
          (should-not-contain "sensitive" (pr-str (j/state "engineer")))
          (should= [] @calls)))))

  (it "never reads without the specific opt-in and an unpaused read-only grant"
    (f/fresh
      (fn [id calls]
        (t/log! t/recent)
        (with-redefs [fs/read-bytes (fn [& _] (throw (Error. "Unauthorized log access")))]
          (f/configure! id f/grant)
          (f/tick!)
          (doseq [grant [(assoc t/grant :scope "other") (assoc t/grant :effects #{:read :write})
                         (assoc t/grant :analyzer "local") (assoc t/grant :approval #{:read})
                         (assoc t/grant :enabled false)]]
            (t/install! id grant)
            (f/tick!))
          (t/install! id t/grant)
          (should (f/denied? "exec-timeouts"))
          (f/pause! id)
          (f/tick!))
        (should= [] @calls)
        (should= [] (f/results)))))

  (it "bounds the tail scan and handles a stale file, log rotation and an elapsed rolling day"
    (f/fresh
      (fn [id _]
        (t/install! id t/grant)
        (t/log! (str t/recent (apply str (repeat 2100 (apply str (repeat 1024 "x"))))
                     "\n" (t/line (.minusSeconds f/at 86401) 20)))
        (let [cursor (atom nil)]
          (sut/check! "engineer" (constantly f/at) cursor)
          (should= [] (f/results))
          (t/log! t/recent)
          (sut/check! "engineer" (constantly f/at) cursor)
          (t/log! (t/line (.plusSeconds f/at 300) 3000))
          (sut/check! "engineer" (constantly (.plusSeconds f/at 86399)) cursor)
          (should= 1 (count (f/results)))
          (sut/check! "engineer" (constantly (.plusSeconds f/at 86400)) cursor)
          (should= [95000 3000] (mapv :timeout-ms (f/results)))))))

  (it "notices a replaced file of the same size"
    (f/fresh
      (fn [id _]
        (t/install! id t/grant)
        (let [cursor (atom nil)
              check! #(sut/check! "engineer" (constantly f/at) cursor)]
          (t/log! (str/replace t/recent "exec__run" "exec__bad"))
          (check!)
          (should= [] (f/results))
          (t/log! t/recent)
          (check!)
          (should= [95000] (mapv :timeout-ms (f/results)))))))

  (it "rechecks permission after scanning and coalesces two concurrent collectors"
    (f/fresh
      (fn [id _]
        (t/install! id t/grant)
        (t/log! t/recent)
        (let [read! fs/read-bytes]
          (with-redefs [fs/read-bytes (fn [disk path off n]
                                        (t/install! id (assoc t/grant :enabled false))
                                        (read! disk path off n))]
            (f/tick!)))
        (should= [] (f/results))
        (t/install! id t/grant)
        (let [jobs (mapv (fn [_] (future (sut/check! "engineer" (constantly f/at)))) [1 2])]
          (run! deref jobs))
        (should= 1 (count (f/results)))))))
