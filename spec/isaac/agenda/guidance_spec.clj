(ns isaac.agenda.guidance-spec
  (:require
    [isaac.agenda.guidance-fixture :as fixture]
    [isaac.agent.llm.prompt.system :as system]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [describe it should= should-contain]]))

(defn- contribution [allow replacement]
  (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
    (filterv #(= :agenda-capture (:id %))
             (system/compose (fixture/inputs {:allow allow} replacement)))))

(describe "Agenda capture guidance"
  (it "teaches one-time scheduling only when the reminder tool is available"
    (let [sections (fn [allow]
                     (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
                       (filterv #(= :agenda-reminder (:id %))
                                (system/compose (fixture/inputs {:allow allow} nil)))))]
      (should= [] (sections [:agenda/record]))
      (let [text (:text (first (sections [:agenda/reminder])))]
        (doseq [term ["agenda__reminder" "events" "watch" "goal-verified" "cannot observe"]]
          (should-contain term text)))))

  (it "only suggests looking up goals when management is granted"
    (let [sections (fn [allow]
                     (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
                       (filterv #(= :agenda-manage (:id %))
                                (system/compose (fixture/inputs {:allow allow} nil)))))]
      (should= [] (sections [:agenda/goal]))
      (should-contain "agenda__manage" (:text (first (sections [:agenda/manage]))))))

  (it "only explains owner handoffs when that tool is granted"
    (let [sections (fn [allow]
                     (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
                       (filterv #(= :agenda-handoff (:id %))
                                (system/compose (fixture/inputs {:allow allow} nil)))))]
      (should= [] (sections [:agenda/record]))
      (should-contain "agenda__handoff" (:text (first (sections [:agenda/handoff]))))))

  (it "teaches eligible crews when to save and when to decline"
    (let [sections (contribution [:agenda/record] nil)
          text (:text (first sections))]
      (should= 1 (count sections))
      (doseq [term ["agenda__record" "what" "when" "standing restrictions" "observe" "receipt" "Never send a confirmation in parallel" "unconfirmed"]]
        (should-contain term text))))

  (it "lets a crew replace the Markdown without granting access"
    (should= ["Check the log."] (mapv :text (contribution [:agenda/record] "Check the log.")))
    (should= [] (contribution [] "Check the log."))))
