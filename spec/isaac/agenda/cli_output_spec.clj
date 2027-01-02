(ns isaac.agenda.cli-output-spec
  (:require [cheshire.core :as json]
            [clojure.edn :as edn]
            [clojure.string :as str]
            [isaac.agenda.capture-fixture :as capture]
            [isaac.agenda.cli-output-fixture :refer [output plan]]
            [isaac.agenda.event-fixture :as events]
            [isaac.agenda.investigation-fixture :as f]
            [isaac.agenda.timeout-fixture :as t]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [describe it should= should-contain should-not-contain]]))

(describe "Agenda CLI output"
  (it "explains empty collections and prints parseable empty values on request"
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (doseq [args [["list" "engineer"] ["goals" "engineer"] ["reviews" "engineer"]
                    ["receipts" "engineer" "tide"] ["investigations" "engineer"]]]
        (should-contain "No " (output args))
        (should= "[]" (str/trim (output (conj args "--edn"))))
        (should= "[]" (str/trim (output (conj args "--json")))))))

  (it "explains the formats and rejects bad options before a write"
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (doseq [flag ["--edn" "--json"]] (should-contain flag (output ["--help"])))
      (doseq [args [["goal" "engineer" "--json" "--edn"] ["goal" "engineer" "--yaml"]]]
        (should= [1 ""] (f/raw args plan)))
      (should= "[]" (str/trim (output ["goals" "engineer" "--edn"])))))

  (it "shows actionable goal details and preserves the full record in both data formats"
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (let [text (output ["goal" "engineer"] plan)
            [goal] (edn/read-string (output ["goals" "engineer" "--edn"]))
            [other] (json/parse-string (output ["--json" "goals" "engineer"]) true)]
        (doseq [part ["Check the stores" "Stock counted" "Count meals" "At dawn" (:id goal) "revision 1"]]
          (should-contain part text))
        (should-not-contain ":history" text)
        (should= (:id goal) (:id other))
        (should= "create" (get-in other [:history 0 :command :op])))))

  (it "summarizes commitments and revisions while keeping receipts minimal"
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (capture/install! (fs/instance) "/ship")
      (let [id (:result (capture/call! capture/request capture/host))
            receipt (output ["receipts" "engineer" "tide-1"])
            list-text (output ["list" "engineer"])
            close (output ["close" "engineer"] (pr-str {:op :kept :revision 1 :id id}))
            history (output ["history" "engineer" id])]
        (should-contain id receipt)
        (should-not-contain "chandlery" receipt)
        (should-not-contain "cordelia" receipt)
        (should-contain "Call the chandlery" list-text)
        (should-contain "cordelia" list-text)
        (should-contain "Kept" close)
        (should-contain "revision 1" history)
        (should-contain "revision 2" history))))

  (it "shows the host timeout, finding, next step and cost without a raw record"
    (f/fresh
      (fn [id _]
        (t/install! id t/grant)
        (t/log! t/recent)
        (f/tick!)
        (let [report (output ["investigations" "engineer"])
              [row] (json/parse-string (output ["investigations" "engineer" "--json"]) true)]
          (should= 95000 (:timeout-ms row))
          (doseq [part ["Host execution timeout" "95 seconds" "Check whether" "Review the findings" "0 tokens"]]
            (should-contain part report))
          (should-not-contain ":timeout-ms" report)))))

  (it "confirms local actions and retains keyword results for automation"
    (f/fresh
      (fn [id _]
        (f/configure! id f/grant)
        (let [args ["failure" "engineer" "preview" "build-1"]
              interest (output ["interest" "engineer"] (pr-str {:op :pause :id id :revision 1}))]
          (should-contain "Paused" interest)
          (should-contain id interest)
          (output ["interest" "engineer"] (pr-str {:op :resume :id id :revision 2}))
          (should-contain "Queued" (output args f/excerpt))
          (should= :duplicate (edn/read-string (output (conj args "--edn") f/excerpt)))
          (should= "duplicate" (json/parse-string (output (conj args "--json") f/excerpt)))))))
  (it "distinguishes a new completion from a duplicate"
    (events/fresh
      (fn [_]
        (let [args ["signal" "engineer" "launch-42"]]
          (should-contain "launch-42" (output args))
          (should-contain "already" (output args))
          (should= "already-finished" (json/parse-string (output (conj args "--json")))))))))
