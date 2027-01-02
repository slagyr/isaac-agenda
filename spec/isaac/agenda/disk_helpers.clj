(ns isaac.agenda.disk-helpers
  (:require [gherclj.core :as g]
            [isaac.agenda.disk-fixture :as f]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]
            [speclj.core :refer [should should= should-contain should-not-contain]]))

(defn setup! []
  (let [root (f/root!)]
    (g/assoc! :disk-root root)
    (nexus/-with-nexus {:root root :fs (fs/real-fs)}
      (g/assoc! :interest (f/setup!)))))

(defn- reopen! [run]
  (nexus/-with-nexus {:root (g/get :disk-root) :fs (fs/real-fs)}
    (f/install! (g/get :interest) f/grant)
    (run)))

(defn- finish! [check]
  (try (reopen! check)
       (finally (f/clean! (g/get :disk-root)))))

(defn assess! [] (reopen! f/report!))

(defn usage! []
  (reopen! (fn []
             (let [text (second (f/raw ["investigations" "engineer" "--pending"] ""))]
               (should-contain "0 bytes available" text)
               (should-contain "cache 60 bytes, build 40 bytes" text)
               (should-not-contain "private" text)))))

(defn waiting! []
  (finish! #(do (should= :approval (:state (f/result)))
                (should (f/exists?)))))

(defn approve! [] (reopen! #(f/decide! "approve")))
(defn decline! [] (reopen! #(f/decide! "decline")))
(defn replace! [] (reopen! f/replace!))
(defn tick! [] (reopen! f/tick!))
(defn process! [] (tick!) (tick!))

(defn verified! []
  (finish! #(do (should= false (f/exists?))
                (should= 40 (.length (f/file "build/nested/output")))
                (should= 200 (.length (f/file "private/secret")))
                (should= 60 (get-in (f/result) [:measurement :free-bytes]))
                (should= :verified (:state (f/goal))))))

(defn declined! []
  (finish! #(do (should (f/exists?))
                (should= :declined (:state (f/result))))))

(defn unchanged! []
  (finish! #(do (should= "new file" (slurp (f/file "cache/expired.tmp")))
                (should= :open (:state (f/goal)))
                (should= :blocked (:state (f/result))))))
