(ns isaac.agenda.guidance-helpers
  (:require
    [gherclj.core :as g]
    [isaac.agenda.capture :as capture]
    [isaac.agenda.guidance-fixture :as fixture]
    [isaac.agent.drive.request :as request]
    [isaac.agent.llm.api.grover :as grover]
    [isaac.agent.llm.api.protocol :as api]
    [isaac.agent.llm.tool-loop :as tool-loop]
    [isaac.agent.tool.registry :as registry]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [should should= should-contain should-not-contain]]))

(defn replace! [text] (g/assoc! :replacement text))

(defn- serve! [question calls policy]
  (let [filesystem (g/get :filesystem)
        provider (grover/make "grover" {})
        host {:caller-crew "engineer" :session-key "bridge" :request-id "tide"}]
    (nexus/-with-nexus {:root "/ship" :fs filesystem}
      (registry/register! {:name "stores__check" :description "Check stores."
                           :parameters {:type "object" :properties {}}
                           :handler (fn [_] {:result "Two meals short."})})
      (let [{:keys [sections tools allowed-tools module-index]} (fixture/inputs policy (g/get :replacement))
            req (request/build-chat-request
                  provider {:crew "engineer" :model "test" :session-name "bridge"
                            :sections sections :tools tools
                            :transcript [{:type "message" :message {:role "user" :content question}}]})
            execute (fn [tool args]
                      (registry/present-result
                        (registry/execute tool args allowed-tools module-index nil {:host-context host})))]
        (grover/reset-queue!)
        (try
          (grover/enqueue! (conj calls {:content "Done."}))
          (tool-loop/run (partial api/chat provider) (partial api/followup-messages provider) req execute)
          (g/assoc! :requests (grover/requests))
          (g/assoc! :entries (capture/open-promises filesystem "/ship" "engineer"))
          (finally (grover/reset-queue!)))))))

(defn- record [what trigger]
  {:tool_call "agenda__record" :arguments {"what" what "when" trigger}})

(defn remind! []
  (serve! "Remind me at four to call the chandlery."
        [(record "Call the chandlery" "2030-05-14T16:00:00Z")] {:allow [:agenda/record]}))

(defn failure! [] (with-redefs [fs/move (constantly false)] (remind!)))

(defn- last-result [request]
  (let [message (last (:messages request))]
    (should= "tool" (:role message))
    (:content message)))

(defn busy! []
  (serve! "Check stores and report shortages after resupply."
        [{:tool_call "stores__check" :arguments {}}
         (record "Report remaining shortages" "after resupply arrives")]
        {:allow [:agenda/record :stores/check]})
  (should= "Two meals short." (last-result (second (g/get :requests)))))

(defn answer! [] (serve! "What is eight plus four?" [] {:allow [:agenda/record]}))
(defn denied! [] (serve! "What is eight plus four?" [] {:allow [:agenda/record] :deny [:agenda/record]}))

(defn- tool-names [request] (mapv #(get-in % [:function :name]) (:tools request)))

(defn- instructions [request]
  (:content (first (filter #(= "system" (:role %)) (:messages request)))))

(defn offered! []
  (doseq [request (g/get :requests)]
    (should-contain "agenda__record" (tool-names request))
    (should-contain "agenda__record" (instructions request))
    (should-contain "Tracking:" (instructions request))))

(defn hidden! []
  (doseq [request (g/get :requests)]
    (should-not-contain "agenda__record" (tool-names request))
    (doseq [text ["agenda__record" "Tracking:" (g/get :replacement)]]
      (should-not-contain text (instructions request)))))

(defn receipt! []
  (let [id (:id (first (g/get :entries)))]
    (should (parse-uuid id))
    (should= id (last-result (last (g/get :requests))))))

(defn error! []
  (should= "Error: Agenda could not confirm capture. Check the turn and storage."
           (last-result (last (g/get :requests)))))

(defn count! [n] (should= n (count (g/get :requests))))
