(ns isaac.agenda.interests
  "The host supplies current operator policy separately from writable memory."
  (:require [clojure.string :as str]
            [isaac.agenda.journal :as j :refer [require!]]))

(defn- text! [s]
  (require! (and (string? s) (not (str/blank? s)) (<= (count s) 4096)))
  s)

(defn- insert! [crew kind fields]
  (let [id (str (random-uuid)) row (assoc fields :id id :revision 1)]
    (j/change! crew (fn [_] [{[kind id] row} row]))))

(defn create! [crew subject party]
  (insert! crew :interest {:subject (text! subject) :party (j/segment! party) :paused? false}))

(defn edit! [crew id revision edits]
  (require! (and (seq edits) (= edits (select-keys edits [:subject :paused?]))))
  (when (contains? edits :subject) (text! (:subject edits)))
  (when (contains? edits :paused?) (require! (boolean? (:paused? edits))))
  (j/change! crew
    (fn [state]
      (let [k [:interest id] old (state k)]
        (require! (and old (= revision (:revision old))))
        (let [row (merge old edits {:revision (inc revision)})]
          [{k row} row])))))

(defn restrict! [crew {:keys [scope release-by note deny] :as rule}]
  (require! (and (= rule (select-keys rule [:scope :release-by :note :deny]))
                 (or (not (contains? rule :deny)) (and (set? deny) (seq deny) (every? keyword? deny)))))
  (j/segment! scope)
  (j/segment! release-by)
  (text! note)
  (insert! crew :rule rule))

(defn release! [crew id principal]
  (j/change! crew
    (fn [state]
      (let [k [:rule id] rule (state k)]
        (require! (and rule (not (:released? rule)) (= principal (:release-by rule))))
        [{k (assoc rule :released? true :revision 2)} id]))))

(defn- denied? [state scope effect]
  (some (fn [[[kind] rule]]
          (and (= kind :rule) (not (:released? rule)) (= scope (:scope rule))
               (contains? (:deny rule) effect)))
        state))

(defn allowed?
  "Upper bound only. The trusted host authenticates requests, supplies grants and checks any approval."
  [state policy {:keys [interest scope effect requested?]}]
  (let [row (state [:interest interest])
        grant (get-in policy [:grants interest])]
    (boolean
      (and (string? scope) (keyword? effect)
           (not (denied? state scope effect))
           (if (true? requested?)
             (contains? (:requested policy) [scope effect])
             (and row (false? (:paused? row)) (true? (:enabled grant))
                  (= scope (:scope grant)) (set? (:effects grant))
                  (contains? (:effects grant) effect)))))))
