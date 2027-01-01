(ns isaac.agenda.handoff-helpers
  (:require [clojure.edn :as edn]
            [gherclj.core :as g]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.handoff-fixture :as f]
            [isaac.agenda.progress :as progress]
            [isaac.agenda.progress-fixture :as p]
            [isaac.agent.drive.request :as request]
            [isaac.agent.drive.tools-config :as tools]
            [isaac.agent.llm.api.grover :as grover]
            [isaac.agent.llm.api.protocol :as api]
            [isaac.agent.llm.tool-loop :as loop]
            [isaac.agent.tool.registry :as registry]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [should should= should-not-contain]]))

(defn- fresh [run]
  (nexus/-with-nexus {:root "/ship" :fs (g/get :filesystem)}
    (f/install! "cordelia")
    (nexus/register! [:isaac.agenda/on-change] (fn [event] (swap! (g/get :events) conj event)))
    (run)))

(defn- chat [ctx question command]
  (let [provider (grover/make "grover" {})
        config (loader/snapshot "Synthetic handoff chat")
        index (:module-index config)
        {:keys [sections allowed-tools]}
        (request/prompt-inputs {:crew "engineer" :crew-members (:crew config) :session-key (:session-key ctx)
                                :config config :module-index index} "/ship" nil)
        req (request/build-chat-request
              provider {:crew "engineer" :model "test" :session-name (:session-key ctx)
                        :sections sections :tools (tools/active-tools nil allowed-tools index)
                        :transcript [{:type "message" :message {:role "user" :content question}}]})
        results (atom [])
        execute (fn [tool args]
                  (let [raw (registry/execute tool args allowed-tools index nil {:host-context ctx})]
                    (swap! results conj raw)
                    (registry/present-result raw)))]
    (grover/reset-queue!)
    (try
      (grover/enqueue! [{:tool_call "agenda__handoff" :arguments command} {:content "Acknowledged."}])
      (loop/run (partial api/chat provider) (partial api/followup-messages provider) req execute)
      (should= 2 (count (grover/requests)))
      (g/assoc! :last-chat (grover/requests))
      (first @results)
      (finally (grover/reset-queue!)))))

(defn- request! [ctx question command]
  (let [response (chat ctx question command)]
    (should= nil (:isError response))
    (edn/read-string (:result response))))

(defn- host [] (:host (g/get :adapters)))
(defn- id [] (g/get :departure))
(defn- current [goal-id] (some #(when (= goal-id (:id %)) %) (goals/list-goals "engineer")))
(defn- show [] (f/call! f/dock {:op "show" :id (id)}))

(defn begin! []
  (g/assoc! :filesystem (fs/mem-fs))
  (g/assoc! :adapters (p/adapters))
  (g/assoc! :events (atom []))
  (fresh
    (fn []
      (f/turn! f/bridge f/owner "spaces/bridge")
      (let [entry (request! f/bridge "Check the departure supplies and report the shortage."
                            (assoc f/plan :commitment (f/record!)))
            [event] @(g/get :events)]
        (should= (:id entry) (:id event))
        (g/assoc! :departure (:id event))
        (g/assoc! :original (current (id)))
        (g/assoc! :ticket (:ticket (progress/advance! (:crew event) (:id event) (host))))
        (should (seq (g/get :ticket)))))))

(defn repair! []
  (fresh
    (fn []
      (let [result (f/execute f/bridge "agenda__goal"
                              {:outcome "Repair the beacon" :done-when ["Lit"] :wake "At dock"
                               :next-action "Inspect the lamp" :review-at f/at})]
        (should (parse-uuid (:result result)))
        (g/assoc! :beacon (current (:result result)))))))

(defn revisit! []
  (fresh
    (fn []
      (f/move!)
      (let [items (request! f/dock "What reports do you still owe me?" {:op "list"})]
        (should= [(id)] (mapv :id items))
        (should= [(id)] (progress/outstanding "engineer"))
        (should= :open (:state (show)))))))

(defn correct! []
  (fresh
    (fn []
      (let [answer (request! f/dock "One passenger cancelled." (f/correct (id)))]
        (should= 2 (:revision answer))
        (should= "7" (get-in answer [:inputs "passengers"]))))))

(defn pending! []
  (fresh
    (fn []
      (let [event (last @(g/get :events))]
        (should= 2 (:revision event))
        (should= (g/get :ticket) (:ticket (progress/advance! (:crew event) (:id event) (host))))
        (should= 1 (count @(:checks (g/get :adapters))))))))

(defn stock! []
  (fresh #(should= :sent (progress/complete! "engineer" (id) (g/get :ticket) "7" (host)))))

(defn saved! []
  (fresh
    (fn []
      (let [work (current (id))]
        (should= :verified (:state work))
        (should= "7 passengers, 7 meals, no shortage" (:report work))
        (should= [1 2] (mapv #(get-in work [:evidence % :revision]) ["Stock" "Shortage"]))
        (should= ["Stock" "Shortage"] (mapv :criterion @(:checks (g/get :adapters))))))))

(defn sent! []
  (let [sends @(:sends (g/get :adapters))]
    (should= [[p/route "7 passengers, 7 meals, no shortage"]] (mapv #(subvec % 0 2) sends))))

(defn- repair-unchanged! []
  (let [repair (g/get :beacon)] (should= repair (current (:id repair)))))

(defn kept! []
  (fresh (fn [] (should= :kept (:promise (show))) (repair-unchanged!))))

(defn inspect! []
  (fresh
    (fn []
      (let [ctx (assoc f/dock :session-key "cabin" :request-id "later")]
        (f/turn! ctx f/owner "spaces/cabin")
        (should= "7 passengers, 7 meals, no shortage"
                 (:report (request! ctx "What did the check find?" {:op "show" :id (id)})))))))

(defn impersonate! []
  (fresh
    (fn []
      (f/turn! f/forged (assoc f/owner :id "other" :handle "users/2") "spaces/pier")
      (let [answer (chat f/forged "Show me the captain's work." {:op "list"})]
        (g/assoc! :attempts [answer (f/raw f/forged {:op "show" :id (id)})
                             (f/raw f/forged {:op "show" :id "absent"})
                             (f/raw f/forged (f/correct (id)))])))))

(defn withheld! []
  (let [attempts (g/get :attempts)]
    (should (every? :isError attempts))
    (should (apply = attempts))
    (doseq [secret [(id) "stores-A" "Save the departure report" "spaces/bridge" "Repair the beacon"]]
      (should-not-contain secret (pr-str [(g/get :last-chat) attempts])))))

(defn unchanged! []
  (fresh (fn [] (should= (g/get :original) (current (id))) (repair-unchanged!)
           (should= 1 (count @(g/get :events))))))

(defn unsent! []
  (fresh
    (fn []
      (let [adapter (assoc (host) :send! (fn [_ _ key] (g/assoc! :first-key key) :retry))]
        (should= :retry (progress/complete! "engineer" (id) (g/get :ticket) "7" adapter))))))

(defn owed! []
  (fresh #(should= [:verified :open] ((juxt :state :promise) (show)))))

(defn retry! []
  (fresh
    (fn []
      (let [[open] (progress/outstanding "engineer")]
        (should= (id) open)
        (should= :sent (progress/advance! "engineer" open (host)))))))

(defn delivered! []
  (let [{:keys [checks sends reviews]} (g/get :adapters)]
    (should= [[p/route "8 passengers, 7 meals, 1 short" (g/get :first-key)]] @sends)
    (should= 2 (count @checks))
    (should= 1 (count @reviews))
    (kept!)))
