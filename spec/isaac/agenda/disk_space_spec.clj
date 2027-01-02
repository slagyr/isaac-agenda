(ns isaac.agenda.disk-space-spec
  (:require [isaac.agenda.disk-fixture :as f]
            [isaac.agenda.disk-space :as space]
            [speclj.core :refer [describe it should should= should-throw]])
  (:import (java.nio.file Files)
           (java.nio.file.attribute FileAttribute)))

(defn- measure [] (space/measure "engineer" "preview" f/settings))

(describe "Bounded workspace measurements"
  (it "rejects unsafe, empty and overlapping paths"
    (doseq [bad [{:directories []} {:directories ["cache" "cache"]} {:directories ["cache" "../private"]}
                 {:disposable "cache/../secret.tmp"} {:disposable "private/secret.tmp"}
                 {:disposable "cache/data"} {:min-free-bytes 101} {:quota-bytes 0}]]
      (should= false (space/valid? (merge f/settings bad)))))

  (it "refuses symlinks without following them"
    (f/fresh
      (fn [_]
        (Files/createSymbolicLink (.toPath (f/file "cache/link")) (.toPath (f/file "private"))
                                  (make-array FileAttribute 0))
        (should-throw Exception (measure))
        (Files/delete (.toPath (f/file "cache/link")))
        (should (.isFile (f/file "private/secret"))))))

  (it "fails closed on a changed file with the same size"
    (f/fresh
      (fn [_]
        (let [before (:target (measure))]
          (Files/move (.toPath (f/file "cache/expired.tmp")) (.toPath (f/file "private/old"))
                      (make-array java.nio.file.CopyOption 0))
          (spit (f/file "cache/expired.tmp") (apply str (repeat 60 "y")))
          (should-throw Exception (space/remove-approved! "engineer" "preview" f/settings before))
          (should (f/exists?))))))

  (it "refuses partial results when the directory tree is too deep"
    (f/fresh
      (fn [_]
        (.mkdirs (f/file "cache/a/b/c/d/e/f/g/h/i/j/k"))
        (should-throw Exception (measure))))))
