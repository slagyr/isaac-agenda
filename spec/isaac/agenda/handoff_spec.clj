(ns isaac.agenda.handoff-spec
  (:require [isaac.agenda.handoff :as sut]
            [isaac.agenda.handoff-fixture :as f]
            [isaac.agenda.goals :as goals]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [around describe it should should= should-not-contain]]))

(describe "Owner handoffs through the Agent tool registry"
  (around [it]
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (f/install! "cordelia")
      (it)))

  (it "only notifies a trusted host of committed changes, and survives observer failure"
    (let [events (atom [])]
      (nexus/register! [:isaac.agenda/on-change]
                       (fn [event]
                         (swap! events conj event)
                         (throw (ex-info "Listener unavailable" {}))))
      (let [{:keys [id]} (f/start!)]
        (f/call! f/bridge {:op "show" :id id})
        (f/call! f/bridge (f/correct id))
        (should (:isError (f/raw f/bridge (f/correct id))))
        (should= [{:crew "engineer" :id id :revision 1 :state :open}
                  {:crew "engineer" :id id :revision 2 :state :open}] @events))))

  (it "links a verified same-turn promise once and projects only this work"
    (let [{:keys [id] :as saved} (f/start!)
          start (assoc f/plan :commitment (f/record!))]
      (should (parse-uuid id))
      (should= false (:log-arguments? (sut/tool {})))
      (should= saved (f/call! f/bridge (update-keys start name)))
      (should= 1 (count (goals/list-goals "engineer")))
      (f/move!)
      (should (:isError (f/raw f/dock start)))
      (should= [id] (mapv :id (f/call! f/dock {:op "list"})))
      (doseq [term ["users/1" "spaces/bridge" "cordelia" ":history" (:commitment start)]]
        (should-not-contain term (pr-str saved)))
      (should= 2 (:revision (f/call! f/dock (f/correct id))))
      (should (:isError (f/raw f/dock (f/correct id))))
      (should= "7" (get-in (f/call! f/dock {:op "show" :id id}) [:inputs "passengers"]))))

  (it "rejects unknown fields, source changes, removed owner and untrusted audiences"
    (let [{:keys [id]} (f/start!)
          cmd {:op "show" :id id}]
      (f/move!)
      (let [store (f/store)
            original (turns/read-turn store "arrival")
            denied (f/raw f/dock {:op "show" :id "missing"})]
        (should (:isError denied))
        (doseq [bad [(assoc cmd :recipient "other") (assoc cmd :op "verify")
                     (assoc (f/correct id) :input "missing") (dissoc (f/correct id) :revision)]]
          (should= denied (f/raw f/dock bad)))
        (doseq [update [{:state :finished} {:crew "other"} {:for (assoc f/owner :id "other")}
                        {:from (assoc f/owner :authenticated false)}
                        {:origin (assoc (:origin original) :dm? false)}
                        {:origin (assoc (:origin original) :parent "helper")}]]
          (turns/update-turn! store "arrival" (merge original update))
          (should= denied (f/raw f/dock cmd))
          (should= denied (f/raw f/dock (f/correct id))))
        (turns/update-turn! store "arrival" original)
        (f/install! nil)
        (should= denied (f/raw f/dock {:op "list"}))
        (f/install! "cordelia")
        (turns/update-turn! store "watch" {:origin {:kind :gchat :dm? false}})
        (should= denied (f/raw f/dock cmd))
        (should= 1 (:revision (first (goals/list-goals "engineer")))))))

  (it "rejects attempts to widen the plan, override host attribution or attach a receipt twice"
    (let [{:keys [id]} (f/start!)
          receipt (f/record!)]
      (doseq [change [{:inputs {"other" "stores-B"}} {:checks []} {:owner "other"}
                      {:checks [{:criterion "Stock" :uses ["lot" "passengers"]}]}]]
        (should (:isError (f/raw f/bridge (merge f/plan {:commitment receipt} change)))))
      (f/turn! f/forged (assoc f/owner :id "visitor" :handle "users/2") "spaces/pier")
      (should (:isError (f/raw f/forged {:op "show" :id id :request_id "watch"
                                        :session_key "bridge" :caller_crew "engineer"})))
      (should= 1 (count (goals/list-goals "engineer")))))

  (it "requires a specific decision and keeps cancellation separate from withdrawal"
    (let [{:keys [id]} (f/start!)
          change #(f/call! f/bridge {:id id :op %1 :revision %2 :decision "Captain asked"})]
      (should= :paused (:state (change "pause" 1)))
      (should= :open (:state (change "resume" 2)))
      (should= [:cancelled :open] ((juxt :state :promise) (change "cancel" 3))))))
