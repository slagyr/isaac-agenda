(ns isaac.agenda.cli-output-fixture
  (:require [isaac.agenda.investigation-fixture :as f]
            [speclj.core :refer [should=]]))

(def plan (pr-str {:op :create :outcome "Check the stores" :done-when ["Stock counted"]
                   :next-action "Count meals" :wake "At dawn" :review-at "2030-05-14T16:00:00Z"}))

(defn output
  ([args] (output args ""))
  ([args input]
   (let [[code out] (f/raw args input)]
     (should= 0 code)
     out)))
