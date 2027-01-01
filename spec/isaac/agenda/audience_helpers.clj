(ns isaac.agenda.audience-helpers
  (:require
    [gherclj.core :as g]
    [isaac.agenda.capture :as capture]
    [isaac.agenda.capture-fixture :as fixture]
    [isaac.agent.drive.request :as request]
    [isaac.agent.llm.api.grover :as grover]
    [isaac.agent.turn.store :as turns]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [should should= should-contain should-not-contain]]))

(defn- contact [id]
  {:kind :contact :id id :comm :gchat :authenticated true :handle (str "users/" id)})

(defn- direct [id]
  (let [party (contact id)]
    {:id "current" :state :running :session "tower" :crew "engineer"
     :from party :for party :origin {:kind :gchat :space "spaces/one" :user (:handle party) :dm? true}}))

(defn seed! []
  (let [filesystem (fs/mem-fs)]
    (g/assoc! :filesystem filesystem)
    (nexus/-with-nexus {:root "/ship" :fs filesystem}
      (fixture/install! filesystem "/ship")
      (doseq [[id action] [["cordelia" "Check private stores"] ["atticus" "Count private lamps"]]]
        (let [turn (assoc (direct id) :id id :session "bridge")]
          (turns/submit! (turns/file-store filesystem "/ship") turn)
          (should (:result (fixture/call! {"what" action "when" "at first light"}
                                          (assoc fixture/host :request-id id)))))))))

(defn- provider-request [selected]
  (request/build-chat-request
    (grover/make "grover" {})
    {:crew "engineer" :model "test" :session-name "tower"
     :transcript [{:type "message" :message {:role "user" :content "Any news?"}}]
     :sections (if (seq selected) [{:id :private-test :text (pr-str selected)}] [])}))

(defn- select! [turn]
  (let [filesystem (g/get :filesystem)]
    (nexus/-with-nexus {:root "/ship" :fs filesystem}
      (when turn (turns/submit! (turns/file-store filesystem "/ship") turn))
      (let [selected (capture/for-turn filesystem "/ship" {:caller-crew "engineer" :request-id "current"
                                                            :session-key "tower"})]
        (g/assoc! :selected selected)
        (g/assoc! :request (provider-request selected))))))

(defn returning! [] (select! (direct "cordelia")))

(defn audience! [kind]
  (let [turn (direct "cordelia")]
    (select!
      (case kind
        "a different contact" (direct "lookout")
        "a matching display name" (assoc-in (direct "lookout") [:from :name] "cordelia")
        "an unauthenticated party" (assoc-in turn [:from :authenticated] false)
        "a public space" (assoc-in turn [:origin :dm?] false)
        "a delegated worker" (assoc turn :from {:kind :crew :id "engineer"})
        "a mismatched beneficiary" (assoc turn :for (contact "atticus"))
        "a shared browser" (assoc-in turn [:origin :kind] :lido)
        "a missing turn" nil
        "an unknown audience" (dissoc turn :origin)))))

(defn own! []
  (should= [{:what "Check private stores" :when "at first light"}] (g/get :selected))
  (should-contain "Check private stores" (pr-str (g/get :request)))
  (should-not-contain "Count private lamps" (pr-str (g/get :request))))

(defn empty-view! []
  (should= [] (g/get :selected))
  (should= (provider-request []) (g/get :request)))
