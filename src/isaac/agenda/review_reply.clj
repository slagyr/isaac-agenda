(ns isaac.agenda.review-reply
  "A possible reply is a reference to waiting work, never an instruction."
  (:require [clojure.string :as str]
            [isaac.agenda.journal :as journal]
            [isaac.agenda.outbound :as outbound]
            [isaac.agenda.reviews :as reviews])
  (:import (java.time Instant)))

(def hint
  "Possible reply to a direct goal review. If relevant, inspect with agenda__manage op review. Clarify ambiguous replies. No permission to start or change work.")

(defn- direct-imessage? [{:keys [handle chat-guid]} target]
  (and (= handle target)
       (or (= target chat-guid)
           (some #(= (str % ";-;" target) chat-guid) ["any" "iMessage" "SMS"]))))

(defn- thread-matches? [{:keys [thread thread-reply?]} {:keys [attempt receipt]}]
  (or (not thread-reply?)
      (when (and (string? thread) (not (str/blank? thread)))
        ;; Google Chat returns the visible marker with the last eight characters.
        (let [id (last (str/split thread #"/"))
              short (subs id (max 0 (- (count id) 8)))]
          (= (:thread receipt) (outbound/fingerprint attempt (str "[thread:" short "]")))))))

(defn- direct-chat? [{:keys [origin from]} target {:keys [attempt receipt] :as offer}]
  (and (true? (:dm? origin)) (not (str/blank? (:space origin)))
       (= (:space receipt) (outbound/fingerprint attempt (:space origin)))
       (= :handle (:kind from)) (= :gchat (:comm from)) (true? (:authenticated from))
       (some? (:user origin)) (= (:user origin) (:id from))
       (every? #(or (nil? %) (= target %)) [(:email origin) (:email from)])
       (thread-matches? origin offer)))

(defn- recipient? [{:keys [origin from parent] :as turn} record {:keys [attempt receipt] :as offer}]
  (and record (nil? parent) (nil? (:parent origin))
       (or (nil? (:for turn)) (= from (:for turn)))
       (= (:route receipt) (outbound/route-id attempt record))
       (case (:kind origin)
         :imessage (and (:imessage/target record)
                        (or (nil? from) (= :submit (:kind from)))
                        (direct-imessage? origin (:imessage/target record)))
         :gchat (and (:gchat/to record) (direct-chat? turn (:gchat/to record) offer))
         false)))

(defn- timely? [{:keys [created-at origin]} offered-at]
  (let [start (Instant/parse offered-at)
        now (Instant/now reviews/*clock*)]
    (and created-at (.isBefore now (.plusSeconds start 86400))
         (every? (fn [stamp]
                   (let [t (Instant/parse stamp)]
                     (and (not (.isBefore t start)) (not (.isAfter t now)))))
                 (remove nil? [created-at (:sent-at origin)])))))

(defn- candidate [crew turn plans state]
  (let [record (:record (outbound/route crew))
        matches (for [{:keys [plan offer] :as row} (reviews/due state plans (Instant/now reviews/*clock*))
                      :when (and (= :sent (:delivery offer))
                                 (= (:revision plan) (get-in offer [:receipt :revision]))
                                 (timely? turn (get-in offer [:receipt :confirmed-at]))
                                 (recipient? turn record offer))]
                  row)]
    (when (= 1 (count matches)) (first matches))))

(defn- turn-key [turn] (select-keys turn [:id :created-at]))

(defn bind! [crew turn plans]
  (when (#{:imessage :gchat} (get-in turn [:origin :kind]))
    (journal/change! crew
      (fn [state]
        (when-let [{:keys [key offer]} (candidate crew turn plans state)]
          (let [prior (:reply-turn offer)]
            (cond
              (nil? prior) [{key (assoc offer :reply-turn (turn-key turn))} hint]
              (= prior (turn-key turn)) [nil hint])))))))

(defn linked-plan [crew turn plans]
  (when-let [{:keys [offer plan]} (candidate crew turn plans (journal/state crew))]
    (when (= (turn-key turn) (:reply-turn offer)) plan)))

(defn- unclear? [input]
  ;; A narrow backstop for common acknowledgments. No phrase grants authority.
  (let [words (-> input str/lower-case (str/replace #"['’]" "")
                  (str/replace #"[^\p{L}\p{N}]+" " ") str/trim)]
    (contains? #{"" "yes" "yeah" "yep" "no" "not yet" "ok" "okay" "sure" "please"
                 "yes please" "do it" "lets do it" "go ahead" "wait" "still thinking"
                 "im still thinking" "im still thinking about it"} words)))

(defn change-allowed? [crew turn work]
  (if (#{:imessage :gchat} (get-in turn [:origin :kind]))
    (let [state (journal/state crew)
          linked-id (some (fn [[[kind id] offer]]
                            (when (and (= :review kind) (= (turn-key turn) (:reply-turn offer))) id))
                          state)]
      (cond
        (nil? linked-id) true
        (unclear? (:input turn)) false
        (not= linked-id (:id work)) true
        :else (and (= :open (:state work))
                   (= (turn-key turn) (get-in (candidate crew turn [work] state) [:offer :reply-turn])))))
    true))
