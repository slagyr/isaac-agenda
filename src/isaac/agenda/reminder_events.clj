(ns isaac.agenda.reminder-events
  "Resolve one-shot conditions from durable facts. Only local operators can signal jobs."
  (:require [clojure.string :as str]
            [isaac.agenda.commitments :as c]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.journal :as j :refer [require!]]
            [isaac.agenda.outbound :as outbound]
            [isaac.agenda.review-reply :as reply]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs])
  (:import (java.time Instant)))

(defn requester? [{:keys [origin from parent] :as turn} record]
  (and record (nil? parent) (nil? (:parent origin))
       (or (nil? (:for turn)) (= from (:for turn)))
       (case (:kind origin)
         :imessage (and (:imessage/target record) (= :submit (:kind from))
                        (reply/direct-imessage? origin (:imessage/target record)))
         :gchat (and (:gchat/to record) (true? (:dm? origin))
                     (not (str/blank? (:space origin))) (not (str/blank? (:user origin)))
                     (= :handle (:kind from)) (= :gchat (:comm from)) (true? (:authenticated from))
                     (= (:user origin) (:id from)) (= (:gchat/to record) (:email from))
                     (or (nil? (:email origin)) (= (:email origin) (:email from))))
         false)))

(defn- job-label [route id]
  (let [label (get-in route [:jobs id])]
    (when (and (string? label) (<= (count label) 160) (not (str/blank? label))
               (string? id) (re-matches #"[A-Za-z0-9][-A-Za-z0-9_.]{0,127}" id))
      label)))

(defn signal!
  "A trusted local job runner calls this after the named run finishes. Never sends."
  [crew id]
  (j/segment! id)
  (let [{:keys [config errors]} (loader/load-config-result {:root (loader/root) :fs (fs/instance)})
        route (get (outbound/configured-routes (:agenda config) :reminder-delivery) crew)
        label (job-label route id)]
    (require! (and (empty? errors) (true? (:enabled route)) label (get-in config [:crew crew])))
    (j/change! crew
      (fn [state]
        (let [key [:job-finished id]]
          (if (state key)
            [nil :already-finished]
            [{key {:at (str (Instant/now)) :label label}} :finished]))))))

(defn- same-requester? [crew record goal]
  (let [{:keys [turn session]} (first (:history goal))]
    (when (goals/standalone? crew goal)
      (let [origin (turns/read-turn (turns/file-store (fs/instance) (loader/root)) (j/segment! turn))]
        (and (= turn (:id origin)) (= session (:session origin))
             (or (nil? (:crew origin)) (= crew (:crew origin)))
             (requester? origin record))))))

(defn available [state {:keys [crew record settings]}]
  (vec
    (concat
      (for [id (sort (keys (:jobs settings)))
            :let [label (job-label settings id)]
            :when (and label (nil? (state [:job-finished id])))]
        {:event "job-finished" :match id :label label})
      (when (:goal-events settings)
        (for [goal (goals/list-goals crew)
              :when (and (= :open (:state goal)) (same-requester? crew record goal))]
          {:event "goal-verified" :match (:id goal) :revision (:revision goal) :label (:outcome goal)})))))

(defn condition [state context {:keys [event match revision] :as args}]
  (let [fields (cond-> #{:op :event :match :what} (= "goal-verified" event) (conj :revision))
        _ (require! (= fields (set (keys (dissoc args :useful-until)))))
        source (some #(when (and (= event (:event %)) (= match (:match %)) (= revision (:revision %))) %)
                     (available state context))]
    (require! source)
    (cond-> {:event event :match match :when (:label source)}
      revision (assoc :goal-revision revision))))

(defn candidates
  "Skip sleeping watches without replaying either journal per watch. The claim rechecks live state."
  [crew state settings now]
  (let [plans (delay (into {} (map (juxt :id identity) (goals/list-goals crew))))]
    (fn [{:keys [event match goal-revision trigger-at useful-until] :as entry}]
      (or (c/reached? now useful-until)
          (case event
            "job-finished" (and (= (:when entry) (job-label settings match))
                                (state [:job-finished match]))
            "goal-verified" (when (:goal-events settings)
                              (when-let [goal (get @plans match)]
                                (or (#{:verified :cancelled} (:state goal))
                                    (> (:plan-revision goal) goal-revision))))
            nil (c/reached? now trigger-at)
            false)))))

(defn status
  "Called under the same lock as the delivery claim, including on the first tick after restart."
  [crew {:keys [settings record]} state {:keys [event match goal-revision] :as entry}]
  (case event
    "job-finished"
    (let [finished (state [:job-finished match])]
      (cond
        (not= (:when entry) (job-label settings match)) :disabled
        (nil? finished) :waiting
        (= (:when entry) (:label finished)) :ready
        :else :missed))
    "goal-verified"
    (if-not (:goal-events settings)
      :disabled
      (let [goal (some #(when (= match (:id %)) %) (goals/list-goals crew))]
        (cond
          (not (same-requester? crew record goal)) :disabled
          (or (= :cancelled (:state goal)) (> (:plan-revision goal) goal-revision)) :missed
          (= :verified (:state goal)) :ready
          :else :waiting)))
    :disabled))
