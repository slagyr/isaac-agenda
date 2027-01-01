(ns isaac.agenda.reminder-helpers
  (:require [gherclj.core :as g]
            [isaac.agenda.commitments :as c]
            [isaac.agenda.outbound-fixture :as d]
            [isaac.agenda.reminder-fixture :as t]
            [isaac.foundation.fs :as fs]
            [speclj.core :refer [should=]]))

(defn ready! []
  (g/assoc! :disk (fs/mem-fs))
  (g/assoc! :events (atom [])))

(defn- restart! [f] (t/reopen (g/get :disk) (g/get :events) f))

(defn- schedule! [args]
  (restart! #(g/assoc! :id (:id (t/call! (t/host) args)))))

(defn keys! [] (schedule! t/request))
(defn expires! [] (schedule! (assoc t/request :useful-until (str t/one))))

(defn- change! [fields]
  (restart! (fn []
          (let [host (t/host)
                [item] (:reminders (t/call! host {:op "list"}))]
            (should= (g/get :id) (:id item))
            (t/call! host (merge fields (select-keys item [:id :revision])))))))

(defn move! [] (change! {:op "reschedule" :at (str t/one)}))
(defn cancel! [] (change! {:op "cancel"}))

(defn- tick! [time] (restart! #(t/tick! time)))
(defn before! [] (tick! (.minusSeconds t/noon 1)))
(defn after! [] (tick! (.plusSeconds t/one 60)))
(defn quiet! [] (should= [] @(g/get :events)))

(defn- received! []
  (should= [{:imessage/target d/phone :content "Reminder: Return the keys"}]
           (mapv #(select-keys (:record %) [:imessage/target :content]) @(g/get :events))))

(defn noon! []
  (tick! t/noon)
  (received!))

(defn- state! [expected]
  (restart! #(should= expected (:state (c/find! "engineer" (g/get :id))))))

(defn kept! []
  (after!)
  (received!)
  (state! :kept))

(defn moved! []
  (tick! t/noon)
  (quiet!)
  (tick! t/one)
  (kept!))

(defn withdrawn! []
  (after!)
  (quiet!)
  (state! :withdrawn))

(defn expired! []
  (quiet!)
  (state! :expired))
