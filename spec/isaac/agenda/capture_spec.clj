(ns isaac.agenda.capture-spec
  (:require
    [clojure.java.io :as io]
    [isaac.agenda.capture :as sut]
    [isaac.agent.tool.registry :as registry]
    [isaac.agent.turn.store :as turns]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [isaac.foundation.logger :as log]
    [speclj.core :refer [around describe it should should= should-not should-not-contain should-throw]]))

(def turn {:id "tide-1" :session "bridge" :from {:kind :crew :id "lookout"}
           :for {:kind :contact :id "cordelia" :authenticated true :name "Captain"}
           :input "Unrelated private conversation"})
(def host {:caller-crew "engineer" :request-id "tide-1" :session-key "bridge"})
(def request {"what" "Call the chandlery" "when" "2030-05-14T16:00:00Z"})

(defn call! [args context]
  (registry/execute "agenda__record" args #{"agenda__record"} nil nil {:host-context context}))

(defn install! [filesystem root]
  (turns/submit! (turns/file-store filesystem root) turn)
  (registry/register! (assoc (sut/record-tool {}) :name "agenda__record")))

(describe "Agenda capture"
  (around [it]
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (install! (fs/instance) "/ship")
      (it)))

  (it "takes attribution from the host and the durable beneficiary, ignoring model claims"
    (let [receipt (call! (assoc request "caller_crew" "lookout" "request_id" "other"
                                "session_key" "other" "state_dir" "/elsewhere") host)
          [record] (sut/open-promises (fs/instance) "/ship" "engineer")]
      (should= (:id record) (:result receipt))
      (should (seq (:id record)))
      (should= {:kind :contact :id "cordelia" :authenticated true} (:recipient record))
      (should= "tide-1" (:turn record))
      (should= "bridge" (:session record))
      (should= "engineer" (:owner record))
      (should= :open (:state record))
      (should-not-contain "Unrelated" (pr-str record))
      (should-not-contain "Captain" (pr-str record))
      (should= [] (sut/open-promises (fs/instance) "/ship" "lookout"))))

  (it "accepts the keyword keys emitted by chat providers and rejects ambiguous duplicates"
    (let [receipt (call! {:what "Call the chandlery" :when "2030-05-14T16:00:00Z"} host)]
      (should (seq (:result receipt)))
      (should= receipt (call! request host))
      (should (:isError (call! (assoc request :what "Other") host)))))

  (it "refuses missing ownership, missing turns, mismatched sessions and arbitrary paths"
    (doseq [context [(dissoc host :caller-crew) (dissoc host :request-id)
                     (assoc host :request-id "missing") (assoc host :session-key "other")
                     (assoc host :caller-crew "../other") (assoc host :request-id "../other")]]
      (should (:isError (call! request context))))
    (should-throw Exception (sut/open-promises (fs/instance) "/ship" ".."))
    (should-not (fs/exists? (fs/instance) "/ship/agenda")))

  (it "refuses incomplete, ill-typed or oversized entries without echoing private details"
    (doseq [args [(dissoc request "when") (assoc request "when" " ") (assoc request "what" nil)
                  (assoc request "what" 5) (assoc request "what" ["call"]) (assoc request "what" "  ")
                  (assoc request "what" (apply str (repeat 4097 "x"))) (assoc request "to" "other")]]
      (let [out (call! args host)]
        (should (:isError out))
        (should-not-contain "chandlery" (str out))))
    (should= [] (sut/open-promises (fs/instance) "/ship" "engineer")))

  (it "keeps separate promises from separate turns and preserves an unauthenticated attribution"
    (turns/submit! (turns/file-store (fs/instance) "/ship")
                   (assoc turn :id "tide-2" :for (assoc (:for turn) :authenticated false)))
    (call! request host)
    (call! request (assoc host :request-id "tide-2"))
    (let [entries (sut/open-promises (fs/instance) "/ship" "engineer")]
      (should= 2 (count entries))
      (should= #{true false} (set (map #(get-in % [:recipient :authenticated]) entries)))))

  (it "refuses to use a delegated sender when an explicit beneficiary is unrecognized"
    (turns/update-turn! (turns/file-store (fs/instance) "/ship") "tide-1"
                        {:for {:kind :handle :id "unknown"}})
    (should (:isError (call! request host)))
    (should= [] (sut/open-promises (fs/instance) "/ship" "engineer")))

  (it "keeps valid and rejected promise text out of Agent's execution logs"
    (log/capture-logs
      (should (seq (:result (call! request host))))
      (should (:isError (call! (assoc request :private "unrecognized field value") host)))
      (let [events @log/captured-logs]
        (should (some #(= :tool/start (:event %)) events))
        (should (some #(= :tool/error-result (:event %)) events))
        (should-not-contain "chandlery" (pr-str events))
        (should-not-contain "2030-05-14" (pr-str events))
        (should-not-contain "unrecognized field value" (pr-str events)))))

  (it "refuses an existing entry if its ownership was changed on disk"
    (let [filesystem (fs/instance)
          id (:result (call! request host))
          path (str "/ship/agenda/engineer/commitments/" id ".edn")]
      (fs/spit filesystem path (pr-str {:id id :owner "lookout" :state :open}))
      (should-throw Exception (sut/open-promises filesystem "/ship" "engineer"))
      (should (:isError (call! request host)))))

  (it "returns no receipt when publication fails"
    (with-redefs [fs/move (constantly false)]
      (should (:isError (call! request host))))
    (should= [] (sut/open-promises (fs/instance) "/ship" "engineer")))

  (it "publishes a single complete receipt for simultaneous retries on disk"
    (let [dir (java.nio.file.Files/createTempDirectory "agenda-spec" (make-array java.nio.file.attribute.FileAttribute 0))
          root (str dir)]
      (try
        (nexus/-with-nexus {:root root :fs (fs/real-fs)}
          (install! (fs/instance) root)
          (let [calls (doall (repeatedly 8 #(future (call! request host))))
                ids (mapv (comp :result deref) calls)]
            (should (every? seq ids))
            (should= 1 (count (set ids)))
            (should= (first ids) (:result (call! (update request "what" str " ") host)))))
        (let [entries (sut/open-promises (fs/real-fs) root "engineer")]
          (should= 1 (count entries))
          (should= "Call the chandlery" (:what (first entries))))
        (finally (doseq [f (reverse (file-seq (io/file root)))] (io/delete-file f)))))))
