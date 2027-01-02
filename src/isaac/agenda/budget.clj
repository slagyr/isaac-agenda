(ns isaac.agenda.budget
  "Trusted proactive execution boundary. Charge full reservations before dispatch."
  (:require [isaac.agenda.policy :as policy]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.interests :as interests]
            [isaac.agenda.journal :as j :refer [require!]]
            [isaac.foundation.config.loader :as loader])
  (:import (java.time Instant ZoneOffset)))

(defn goal! [crew id]
  (let [goal (some #(when (= id (:id %)) %) (goals/list-goals crew))]
    (require! (= :open (:state goal)))
    goal))

(defn account-id [state goal]
  (let [id (get state [:paying goal])]
    (require! (and id (get state [:account id])))
    id))

(defn open!
  "Only the trusted host admitting an independent investigation may allocate a root."
  [crew goal interest host]
  (j/change! crew
    (fn [state]
      (let [policy (policy/current crew host) grant (get-in policy [:grants interest])]
        (goal! crew goal)
        (require! (and (nil? (state [:paying goal])) (pos-int? (:limit grant))
                       (pos-int? (:daily policy)) (true? (:enabled grant))
                       (false? (get-in state [[:interest interest] :paused?]))))
        [{[:paying goal] goal
          [:account goal] {:interest interest :spent 0 :findings []}} goal]))))

(defn discover! [crew parent child]
  (j/change! crew
    (fn [state]
      (goal! crew parent)
      (goal! crew child)
      (require! (nil? (state [:paying child])))
      (let [id (account-id state parent)]
        [{[:paying child] id} id]))))

(defn- cost [{:keys [effect input cached output] :as request}]
  (if (= :model effect)
    (do (require! (and (nat-int? input) (nat-int? cached) (pos-int? output)))
        (+ input cached output))
    (do (require! (empty? (select-keys request [:input :cached :output]))) 0)))

(defn- follow-up-policy! [crew state root account request user-policy]
  ;; The assessment is verified. Only its explicitly authorized successor can use the account.
  (let [{:keys [number effects ceiling]} (:follow-up account)
        {:keys [scope goal revision effect]} request
        source (get-in state [[:promotion number] :source])
        row (state source)
        active (policy/matching-source (loader/snapshot "Agenda follow-up") crew row)
        id (:interest account)
        grant (get-in active [:grants id])
        supplied (get-in user-policy [:grants id])]
    (require! (and (= :promoted (:state row)) (= root (:goal row)) (= goal (:follow-up row))
                   (= 1 revision) (= scope (:scope row)) (= id (:interest row))
                   (contains? effects effect) (pos-int? (:daily user-policy))
                   (pos-int? (:limit supplied))
                   (interests/allowed? state active {:interest id :scope scope :effect effect})
                   (not (contains? (:approval grant) effect))))
    (-> user-policy
        (update :daily min (:daily active))
        (update-in [:grants id :limit] min ceiling (:limit grant)))))

(defn- authorize! [crew state {:keys [goal revision scope effect operation] :as req} host]
  (let [id (account-id state goal)
        account (state [:account id])
        current (policy/current crew host)
        policy (if (:follow-up account)
                 (follow-up-policy! crew state id account req current)
                 (do (goal! crew id) current))
        interest (:interest account)
        grant (get-in policy [:grants interest])
        approval (:approval grant)]
    (j/segment! operation)
    (require! (and (= revision (:revision (goal! crew goal)))
                   (= req (select-keys req [:goal :revision :scope :effect :operation :input :cached :output]))
                   (interests/allowed? state policy {:interest interest :scope scope :effect effect})
                   (or (not (contains? host :guard)) (true? ((:guard host) state policy req)))
                   (set? approval)
                   (or (not (contains? approval effect))
                       (and (set? (:approved policy)) (contains? (:approved policy) req)))))
    [id account policy grant]))

(defn- day [host]
  (str (.toLocalDate (.atOffset (Instant/parse ((:now host))) ZoneOffset/UTC))))

(defn- reserve! [crew request host]
  (j/change! crew
    (fn [state]
      (let [[id account policy grant] (authorize! crew state request host)
            n (cost request)
            daily [:day (day host)]
            used (+ (get state daily 0) n)
            spent (+ (:spent account) n)
            effect-key [:effect request]
            token (str (random-uuid))
            hold {:id id :token token :daily daily :reserved n :request request}]
        (require! (and (not (:pending account)) (not (:uncertain account))
                       (not (state effect-key))))
        (when-not (and (<= spent (:limit grant)) (<= used (:daily policy)))
          (throw (ex-info "Agenda token allowance exceeded" {:reason :budget})))
        [{[:account id] (assoc account :spent spent :pending hold)
          daily used} hold]))))

(defn- recheck! [crew {:keys [request token daily]} host]
  (j/change! crew
    (fn [state]
      (let [[_ account policy grant] (authorize! crew state request host)]
        (require! (and (= token (get-in account [:pending :token]))
                       (= daily [:day (day host)]) (<= (state daily) (:daily policy))
                       (<= (:spent account) (:limit grant))))
        [nil true]))))

(defn- settle! [crew {:keys [request id token reserved]} result]
  (j/change! crew
    (fn [state]
      (let [k [:account id] account (state k)
            model? (= :model (:effect request))
            {:keys [tokens finding done?]} result
            ok? (if model? (and (nat-int? tokens) (<= tokens reserved)) (true? done?))]
        (require! (= token (get-in account [:pending :token])))
        [(cond-> {k (cond-> (dissoc account :pending)
                      (not ok?) (assoc :uncertain token)
                      (and (string? finding) (<= (count finding) 4096)) (update :findings conj finding))
                  [:attempt token] {:confirmed? ok? :tokens tokens}}
           (and ok? (not model?)) (assoc [:effect request] token))
         ok?]))))

(defn execute!
  "invoke must implement exactly the bounded operation. Unknown attempts stop the account."
  [crew request host invoke]
  (let [hold (reserve! crew request host)
        result (try
                 (recheck! crew hold host)
                 (invoke request)
                 (catch Exception e
                   (settle! crew hold nil)
                   (throw e)))]
    (require! (settle! crew hold result))
    result))
