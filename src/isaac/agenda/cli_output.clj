(ns isaac.agenda.cli-output
  "Plain-text views of local operator results. Structured formats use the original values."
  (:require [clojure.string :as str]))

(defn- lines [& parts] (str/join "\n" (remove nil? parts)))

(defn- field [label value]
  (when (some? value) (format "  %-12s %s" label value)))

(defn- words [k] (when k (str/replace (name k) "-" " ")))

(defn- identity-line [{:keys [id revision]}]
  (when id (field "ID" (str id "  (revision " revision ")"))))

(defn- commitment [{:keys [what state recipient delivery changed-at created-at due-at useful-until] :as row}]
  (lines (str (str/capitalize (words state)) " — " what)
         (identity-line row)
         (field "For" (if (= :direct (:kind recipient)) "Direct reminder" (:id recipient)))
         (field "When" (:when row))
         (when (not= (:when row) due-at) (field "Due" due-at))
         (field "Useful until" useful-until)
         (field "Delivery" (words delivery))
         (field "Changed" (or changed-at created-at))))

(defn- goal [{:keys [outcome state next-action review-at wake needs commitments done-when evidence] :as row}]
  (lines (str (str/capitalize (words state)) " — " outcome)
         (identity-line row)
         (when (#{:open :paused} state)
           (lines (field "Next" next-action) (field "Waiting for" wake) (field "Review" review-at)))
         (when (seq needs) (field "Needs" (str/join ", " needs)))
         (when (seq commitments) (field "Promises" (str/join ", " commitments)))
         (str/join "\n" (for [check done-when]
                          (if-let [finding (get-in evidence [check :finding])]
                            (field "Checked" (str check " — " finding))
                            (field "To verify" check))))))

(defn- review [{:keys [outcome wake review-at offered-at delivery fits?] :as row}]
  (lines (str "Review due — " outcome)
         (identity-line row)
         (field "Waiting for" wake) (field "Review" review-at)
         (field "Offered" offered-at) (field "Delivery" (words delivery))
         (when (false? fits?) "  Too long for a reminder.")))

(defn- timeout-limit [ms]
  (cond
    (= 1000 ms) "1 second"
    (zero? (mod ms 1000)) (str (quot ms 1000) " seconds")
    :else (str ms " ms")))

(defn- decisions [crew number proposal]
  (let [command #(str "isaac agenda cleanup " crew " " number " " % " " (:id proposal))]
    (lines (field "Decline" (command "decline"))
           (field "Approve" (command "approve")))))

(defn- investigation [crew {:keys [scope run state reason timeout-ms observed-at reported-at
                              category findings next-action goal spent number reviewed-at follow-up effects limit
                              proposal measurement]}]
  (lines (str "#" number "  "
              (if timeout-ms
                (str "Host execution timeout (" (timeout-limit timeout-ms) ")")
                (str scope " / " run))
              " — " (case state
                      :review "ready for review"
                      :approval "Awaiting approval"
                      (str/capitalize (words state))))
         (when timeout-ms (field "Run" run))
         (if observed-at (field "Observed" observed-at) (field "Reported" reported-at))
         (when-not timeout-ms (field "Category" (words category)))
         (when measurement
           (field "Free space" (str (:free-bytes measurement) " bytes available, "
                                    (:min-free-bytes measurement) " required")))
         (when (#{:approval :approved} state)
           (lines (field "Delete" (str (:path proposal) " (" (:bytes proposal) " bytes)"))
                  (field "Expires" (:expires-at proposal))))
         (field "Reason" (words reason))
         (when (seq findings) (str/join "\n" (map #(field "Finding" %) findings)))
         (field "Next" next-action)
         (when (= :approval state) (decisions crew number proposal))
         (field "Reviewed" reviewed-at)
         (field "Goal" goal)
         (field "Follow-up" follow-up)
         (when effects (field "Permission" (str (str/join ", " (sort (map name effects)))
                                                " (up to " limit " additional tokens)")))
         (field "Model usage" (str spent (if (= 1 spent) " token" " tokens")))))

(defn- rows [items render empty-message]
  (if (seq items) (str/join "\n\n" (map render items)) empty-message))

(defn human [[command crew arg run] result options]
  (let [text
        (case command
          ("cleanup" "review") (investigation crew result)
          "investigations" (rows result (partial investigation crew)
                                 (str (if (:pending options) "No pending investigations for "
                                          "No investigations for ") crew "."))
          "list" (rows result commitment (str "No open commitments for " crew "."))
          "history" (rows result #(commitment (assoc % :id arg)) (str "No history for " arg "."))
          "close" (commitment result)
          "goals" (rows result goal (str "No goals for " crew "."))
          "goal" (goal result)
          "reviews" (rows result review (str "No reviews due for " crew "."))
          "receipts" (rows result #(str "Saved " (:id %) " in turn " (:turn %) ".")
                           (str "No receipts for " crew " in turn " arg "."))
          "interest" (lines (str (if (:paused? result) "Paused" "Active") " — " (:subject result))
                            (identity-line result) (field "For" (:party result)))
          "failure" (str (case result :queued "Queued investigation for " :duplicate "Already reported ")
                         arg " / " run ".")
          "signal" (str "Job " arg (case result :finished " marked finished."
                                         :already-finished " was already marked finished.")))]
    (str/replace text #"[\x00-\x09\x0B-\x1F\x7F-\x9F]" " ")))
