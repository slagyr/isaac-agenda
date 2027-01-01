(ns isaac.agenda.policy
  "Only operator settings enter through the loaded configuration snapshot."
  (:require [isaac.foundation.config.loader :as loader]))

(defn- settings [crew]
  (get-in (loader/snapshot "Agenda operator policy") [:crew crew :agenda]))

(defn goal-access [crew]
  (select-keys (settings crew) [:crew-goals :lido-owner :goal-awareness :goal-reviews]))

(defn owner-contact [crew] (:owner-contact (settings crew)))

(defn limits [crew]
  (select-keys (settings crew) [:daily :grants]))

(defn observer [crew model]
  (get-in (settings crew) [:observers model]))

(defn current [crew host]
  (if-let [resolve-policy (:policy host)] (resolve-policy) (limits crew)))
