(ns isaac.agenda.disk-work-spec
  (:require [cheshire.core :as json]
            [isaac.agenda.disk-fixture :as f]
            [isaac.agenda.disk-space :as space]
            [isaac.agenda.investigation-fixture :as inv]
            [isaac.agenda.journal :as j]
            [isaac.agenda.goals :as goals]
            [isaac.foundation.config.loader :as loader]
            [speclj.core :refer [describe it should should= should-throw should-contain should-not-contain]]))

(describe "Sandbox storage follow-through"
  (it "ranks only authorized directories and asks before removing a named temporary file"
    (f/fresh
      (fn [_]
        (f/report!)
        (let [row (f/result)
              text (second (f/raw ["investigations" "engineer" "--pending"] ""))]
          (should= :approval (:state row))
          (should= 0 (get-in row [:measurement :free-bytes]))
          (should= [{:directory "cache" :bytes 60} {:directory "build" :bytes 40}]
                   (get-in row [:measurement :directories]))
          (should= "cache/expired.tmp" (get-in row [:proposal :path]))
          (should-contain "cache/expired.tmp" text)
          (should-contain "Awaiting approval" text)
          (doseq [action ["decline" "approve"]]
            (should-contain (str "isaac agenda cleanup engineer 1 " action " " (f/token)) text))
          (should-not-contain "private" (pr-str row))
          (should= [1 ""] (f/raw (f/args "approve" "wrong") ""))
          (f/tick!)
          (should (f/exists?))
          (should= :open (:state (f/goal)))))))

  (it "consumes one exact approval and verifies fresh measurements on the next tick"
    (f/fresh
      (fn [_]
        (f/report!)
        (let [args (f/args "approve" (f/token))]
          (should= "approved" (:state (json/parse-string (second (f/raw (conj args "--json") "")) true)))
          (should (f/exists?))
          (f/tick!)
          (should= :verifying (:state (f/result)))
          (should= false (f/exists?))
          (should= :open (:state (f/goal)))
          (f/tick!)
          (should= 60 (get-in (f/result) [:measurement :free-bytes]))
          (should= :verified (:state (f/goal)))
          (should= :review (:state (f/result)))
          (should= 0 (:spent (f/result)))
          (should= [1 ""] (f/raw args ""))
          (f/replace!)
          (f/tick!)
          (should= "new file" (slurp (f/file "cache/expired.tmp")))))))

  (it "refuses approval after a decline"
    (f/fresh
      (fn [_]
        (f/report!)
        (let [args (f/args "approve" (f/token))]
          (f/decide! "decline")
          (should= [1 ""] (f/raw args ""))
          (f/tick!)
          (should= :declined (:state (f/result)))
          (should (f/exists?))))))

  (it "checks the target, interest, source, grant, goal and expiry again before dispatch"
    (doseq [change [:replace :pause :grant :scope :goal :expired]]
      (f/fresh
        (fn [id]
          (f/report!)
          (f/decide! "approve")
          (case change
            :replace (f/replace!)
            :pause (f/command ["interest" "engineer"] (pr-str {:op :pause :id id :revision 1}))
            :grant (f/install! id (assoc f/grant :approval #{}))
            :scope (f/install! id (assoc-in f/grant [:disk :disposable] "cache/other.tmp"))
            :goal (goals/submit! "engineer" {:op :pause :id (:id (f/goal)) :revision 1 :decision "Hold"})
            :expired nil)
          (if (= :expired change)
            (with-redefs [inv/at (.plusSeconds (java.time.Instant/now) 3601)] (inv/tick!))
            (f/tick!))
          (should (f/exists?))
          (should= :blocked (:state (f/result)))))))

  (it "does not verify a cleanup if new writes have used the space"
    (f/fresh
      (fn [_]
        (f/report!)
        (f/decide! "approve")
        (f/tick!)
        (spit (f/file "cache/new") (apply str (repeat 60 "x")))
        (f/tick!)
        (should= :blocked (:state (f/result)))
        (should= :open (:state (f/goal))))))

  (it "keeps an approved file when the quota changes make cleanup unnecessary or insufficient"
    (doseq [size [0 90]]
      (f/fresh
        (fn [_]
          (f/report!)
          (f/decide! "approve")
          (spit (f/file "build/nested/output") (apply str (repeat size "y")))
          (f/tick!)
          (should (f/exists?))
          (should= (if (zero? size) :review :blocked) (:state (f/result)))
          (should= (if (zero? size) :verified :open) (:state (f/goal)))))))

  (it "keeps a read-only grant useful without ever proposing deletion"
    (f/fresh
      (fn [id]
        (f/install! id (assoc inv/grant :disk (dissoc f/settings :disposable)))
        (f/report!)
        (should= [:blocked :space nil] (mapv (f/result) [:state :reason :proposal]))
        (should= 0 (get-in (f/result) [:measurement :free-bytes]))
        (should (f/exists?)))))

  (it "rejects a broader grant or a cleanup without the approval gate"
    (f/fresh
      (fn [id]
        (doseq [grant [(assoc f/grant :approval #{})
                       (assoc f/grant :effects #{:read :delete :write})
                       (assoc-in f/grant [:disk :disposable] "../data.tmp")
                       (assoc f/grant :analyzer "local")]]
          (f/install! id grant)
          (should= [1 ""] (f/raw ["failure" "engineer" "preview" "run"] inv/excerpt)))
        (should= nil (f/result)))))

  (it "respects a grant revoked on disk before the daemon reloads"
    (doseq [phase [:queued :approved]]
      (f/fresh
        (fn [_]
          (if (= :queued phase)
            (f/command ["failure" "engineer" "preview" "build-1"] "ENOSPC")
            (do (f/report!) (f/decide! "approve")))
          (spit (str (loader/root) "/config/isaac.edn")
                (pr-str {:defaults {:frequencies {:crew :engineer}} :crew {:engineer {}}}))
          (let [calls (atom 0) measure space/measure]
            (with-redefs [space/measure (fn [& args] (swap! calls inc) (apply measure args))]
              (f/tick!))
            (should= 0 @calls)
            (should= [:blocked :denied] (mapv (f/result) [:state :reason]))
            (should (f/exists?)))))))

  (it "distinguishes an unsafe measurement from an uncertain deletion"
    (doseq [stage [:initial :preflight :verification]]
      (f/fresh
        (fn [_]
          (when-not (= :initial stage)
            (f/report!)
            (f/decide! "approve")
            (when (= :verification stage) (f/tick!)))
          (with-redefs [space/measure (fn [& _] (throw (java.io.IOException. "private/secret")))]
            (if (= :initial stage) (f/report!) (f/tick!)))
          (let [row (f/result)]
            (should= [:blocked :measurement] (mapv row [:state :reason]))
            (should-not-contain "private/secret" (pr-str row))
            (should-contain (if (= :verification stage) "Cleanup recorded" "No cleanup ran") (:next-action row))
            (should= :open (:state (f/goal)))
            (should= (not= :verification stage) (f/exists?)))))))

  (it "stops on uncertain removal and never retries even if the same name reappears"
    (f/fresh
      (fn [_]
        (f/report!)
        (f/decide! "approve")
        (let [remove! space/remove-approved!]
          (with-redefs [space/remove-approved! (fn [& args]
                                                 (apply remove! args)
                                                 (throw (ex-info "Lost confirmation" {})))]
            (f/tick!)))
        (should= false (f/exists?))
        (should= :unknown (:state (f/result)))
        (f/replace!)
        (f/tick!)
        (should= "new file" (slurp (f/file "cache/expired.tmp")))
        (should= :open (:state (f/goal))))))

  (it "recovers a confirmed removal across a crash before the verification state is written"
    (f/fresh
      (fn [_]
        (f/report!)
        (f/decide! "approve")
        (let [publish j/publish!]
          (with-redefs [j/publish! (fn [disk path event]
                                     (when (= :verifying (get-in event [:changes [:investigation "preview" "build-1"] :state]))
                                       (throw (Error. "Simulated power loss")))
                                     (publish disk path event))]
            (should-throw Error (f/tick!))))
        (should= :claimed (:state (f/result)))
        (should= false (f/exists?))
        (f/tick!)
        (should= :review (:state (f/result)))
        (should= :verified (:state (f/goal))))))

  (it "leaves non-storage failures in the ordinary review flow"
    (f/fresh
      (fn [_]
        (f/command ["failure" "engineer" "preview" "tests"] "Tests failed")
        (f/tick!)
        (should= [:review nil] (mapv (f/result) [:state :proposal]))
        (should (f/exists?))))))
