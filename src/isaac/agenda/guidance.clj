(ns isaac.agenda.guidance
  (:require
    [clojure.java.io :as io]
    [clojure.string :as str]))

(def ^:private text
  (-> (io/resource "isaac/agenda/system-prompt/agenda-capture.md")
      (slurp :encoding "UTF-8")
      str/trim-newline))

(defn section [_]
  {:text text :requires-tool "agenda__record"})

(def ^:private handoff-text
  (-> (io/resource "isaac/agenda/system-prompt/agenda-handoff.md")
      (slurp :encoding "UTF-8")
      str/trim-newline))

(defn handoff [_]
  {:text handoff-text :requires-tool "agenda__handoff"})

(def ^:private manage-text
  (-> (io/resource "isaac/agenda/system-prompt/agenda-manage.md")
      (slurp :encoding "UTF-8")
      str/trim-newline))

(defn manage [_]
  {:text manage-text :requires-tool "agenda__manage"})

(def ^:private reminder-text
  (-> (io/resource "isaac/agenda/system-prompt/agenda-reminder.md")
      (slurp :encoding "UTF-8")
      str/trim-newline))

(defn reminder [_]
  {:text reminder-text :requires-tool "agenda__reminder"})
