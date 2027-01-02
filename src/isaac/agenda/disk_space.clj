(ns isaac.agenda.disk-space
  "Metadata only, under an operator-owned Unix sandbox. No command execution or arbitrary deletion."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [isaac.agenda.journal :as j :refer [require!]]
            [isaac.foundation.config.loader :as loader]
            [isaac.foundation.fs :as fs])
  (:import (java.nio.file Files LinkOption CopyOption StandardCopyOption Path)
           (java.nio.file.attribute FileAttribute)))

(defn valid? [{:keys [directories quota-bytes min-free-bytes disposable]}]
  (boolean
    (and (sequential? directories) (<= 1 (count directories) 8)
         (every? #(and (string? %) (re-matches #"[a-z0-9][a-z0-9_-]{0,63}" %)) directories)
         (apply distinct? directories)
         (pos-int? quota-bytes) (pos-int? min-free-bytes) (<= min-free-bytes quota-bytes)
         (or (nil? disposable)
             (and (string? disposable)
                  (re-matches #"[a-z0-9_-]+/[a-z0-9][a-z0-9._-]{0,80}\.tmp" disposable)
                  (some #{(first (str/split disposable #"/"))} directories))))))

(def ^:private no-follow (into-array LinkOption [LinkOption/NOFOLLOW_LINKS]))

(defn- attrs [path]
  (Files/readAttributes path "unix:dev,ino,nlink,size,isRegularFile,isDirectory,lastModifiedTime,ctime" no-follow))

(defn- directory! [parent name device]
  (let [path (.resolve ^Path parent ^String name)
        a (attrs path)]
    (require! (and (get a "isDirectory") (= device (get a "dev"))))
    path))

(defn- workspace [crew scope settings]
  (require! (and (valid? settings) (= (type (fs/instance)) (type (fs/real-fs)))))
  (let [root (.toPath (io/file (loader/root)))
        device (get (attrs root) "dev")]
    (require! (and (.isAbsolute root) (= root (.toRealPath root (make-array LinkOption 0)))))
    {:root root :device device
     :base (reduce #(directory! %1 %2 device) root
                   ["agenda-sandbox" (j/segment! crew) (j/segment! scope)])}))

(defn- fingerprint [a]
  (require! (and (get a "isRegularFile") (= 1 (get a "nlink"))))
  {:device (get a "dev") :inode (get a "ino") :bytes (get a "size")
   :modified (str (get a "lastModifiedTime")) :changed (str (get a "ctime"))})

(defn- total! [{:keys [device remaining candidate target] :as scan} path depth]
  (require! (<= depth 8))
  (with-open [stream (Files/newDirectoryStream path)]
    (reduce
      (fn [total child]
        (require! (not (neg? (vswap! remaining dec))))
        (let [a (attrs child)]
          (require! (= device (get a "dev")))
          (+ total
             (if (get a "isDirectory")
               (total! scan child (inc depth))
               (let [info (fingerprint a)]
                 (when (= child candidate) (vreset! target info))
                 (:bytes info))))))
      0 (iterator-seq (.iterator ^Iterable stream)))))

(defn measure [crew scope {:keys [directories disposable quota-bytes min-free-bytes] :as settings}]
  (let [{:keys [base device] :as workspace} (workspace crew scope settings)
        scan (assoc workspace :remaining (volatile! 4096) :target (volatile! nil)
                              :candidate (when disposable (.resolve ^Path base ^String disposable)))
        usage (mapv (fn [name]
                      {:directory name :bytes (total! scan (directory! base name device) 1)})
                    directories)
        used (reduce + (map :bytes usage))
        space (.getUsableSpace (.toFile ^Path base))]
    (require! (pos? space))
    {:directories (vec (sort-by (comp - :bytes) usage))
     :volume-free-bytes space :free-bytes (min space (max 0 (- quota-bytes used)))
     :used-bytes used :min-free-bytes min-free-bytes :target @(:target scan)}))

(defn remove-approved! [crew scope {:keys [disposable] :as settings} expected]
  ;; Recheck the actual object after an atomic move into a private directory.
  ;; An interrupted or mismatched move stays there for operator inspection.
  (let [{:keys [root base device]} (workspace crew scope settings)
        [folder file] (str/split disposable #"/")
        source (.resolve ^Path (directory! base folder device) ^String file)]
    (require! (= expected (fingerprint (attrs source))))
    (let [holding (Files/createTempDirectory root ".agenda-hold-" (make-array FileAttribute 0))
          held (.resolve holding "approved.tmp")]
      (Files/move source held (into-array CopyOption [StandardCopyOption/ATOMIC_MOVE]))
      ;; Rename changes ctime. Identity, size and last content modification must still match.
      (require! (= (dissoc expected :changed) (dissoc (fingerprint (attrs held)) :changed)))
      (Files/delete held)
      (Files/delete holding)
      {:done? true :finding (str "Removed the approved temporary file " disposable ".")})))
