(ns isaac.agenda.awareness
  "Optional, read-only recall of one standalone goal in a direct conversation."
  (:require [clojure.set :as set]
            [clojure.string :as str]
            [isaac.agenda.goals :as goals]
            [isaac.agenda.manage :as manage]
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

(defn- strongest [crew topic]
  (let [matches (for [work (goals/list-goals crew)
                      :when (and (= :open (:state work)) (manage/standalone? crew work))
                      :let [score (count (set/intersection topic (terms (:outcome work))))]
                      :when (pos? score)]
                  [score work])
        [[best work] [runner-up]] (sort-by first > matches)]
    (when (and best (not= best runner-up)) work)))

(defn- reminder [{:keys [outcome wake]}]
  (let [text (str "Open crew goal — " outcome "\nWait condition — " wake)]
    (when (<= (count text) 512) text)))

(defn- lookup [root crew host]
  (let [turn (goals/check-turn! (fs/instance) root crew host)]
    (when (direct? turn)
      (let [topic (terms (:input turn))]
        (when (seq topic)
          (some-> (strongest crew topic) reminder))))))

(defn note [{:keys [crew] :as host}]
  (try
    (let [{:keys [crew-goals goal-awareness lido-owner]} (policy/goal-access crew)]
      (when (and (true? crew-goals) (true? goal-awareness) (nil? lido-owner))
        (let [root (loader/root)]
          (turns/with-turn-lock root #(lookup root crew host)))))
    (catch Exception _ nil)))
