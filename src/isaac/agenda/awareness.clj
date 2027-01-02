(ns isaac.agenda.awareness
  "Offer at most one topical goal or due review during a conversation."
  (:require [clojure.set :as set]
            [clojure.string :as str]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.investigation-review :as investigation-review]
            [isaac.agenda.review-reply :as reply]
            [isaac.agenda.reviews :as reviews]
            [isaac.agenda.policy :as policy]
            [isaac.agent.turn.store :as turns]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs]))

(defn- direct? [{:keys [from origin parent] :as turn}]
  (and (#{:cli :acp :lido :gchat :discord :imessage} (:kind origin))
       (not= :crew (:kind from))
       (or (nil? (:for turn)) (= from (:for turn)))
       (nil? parent) (nil? (:parent origin))))

(def ^:private common
  #{"about" "after" "again" "also" "before" "check" "could" "current" "done"
    "from" "give" "goal" "have" "help" "into" "just" "know" "make" "need"
    "next" "open" "plan" "please" "progress" "review" "should" "start" "status"
    "still" "tell" "that" "their" "them" "then" "there" "these" "they" "this"
    "today" "update" "want" "what" "when" "where" "which" "will" "with"
    "work" "working" "would" "your"})

(defn- singular [word]
  (if (> (count word) 4)
    (str/replace word #"ies$|(?<!s)s$" #(if (= "ies" %) "y" ""))
    word))

(defn- terms [text]
  (when (string? text)
    (into #{} (comp (filter #(>= (count %) 4)) (map singular) (remove common))
          (re-seq #"[\p{L}\p{N}]+" (str/lower-case text)))))

(defn- strongest [plans topic]
  (let [matches (for [work plans
                      :let [score (count (set/intersection topic (terms (:outcome work))))]
                      :when (pos? score)]
                  [score work])
        [[best work] [runner-up]] (sort-by first > matches)]
    (when best (if (= best runner-up) ::ambiguous work))))

(defn- reminder [{:keys [outcome wake]}]
  (let [text (str "Open crew goal — " outcome "\nWait condition — " wake)]
    (when (<= (count text) 512) text)))

(defn- select-note [crew turn topic review?]
  (let [plans (reviews/open-plans crew)
        match (when (seq topic) (strongest plans topic))]
    (when (not= ::ambiguous match)
      (or (when (and (nil? match) (seq plans)) (reply/bind! crew turn plans))
          (when (and review? (seq plans))
            (reviews/offer! crew (:id turn) (if match [match] plans)))
          (some-> match reminder)))))

(defn- lookup [root crew host channels notices]
  (let [{:keys [input origin] :as turn} (goals/check-turn! (fs/instance) root crew host)]
    (when (and (direct? turn) (string? input) (not (str/blank? input)))
      (let [topic (terms input)
            review? (and (#{:cli :lido} (:kind origin)) (true? (get channels (:kind origin))))]
        (or (when (or review? (seq topic) (#{:imessage :gchat} (:kind origin)))
              (select-note crew turn topic review?))
            (investigation-review/offer! crew turn notices))))))

(defn note [{:keys [crew] :as host}]
  (try
    (let [{:keys [crew-goals goal-awareness lido-owner goal-reviews investigation-reviews]} (policy/goal-access crew)]
      (when (and (true? crew-goals) (true? goal-awareness) (nil? lido-owner))
        (let [root (loader/root)]
          (turns/with-turn-lock root #(lookup root crew host goal-reviews investigation-reviews)))))
    (catch Exception _ nil)))
