(ns isaac.agenda.policy
  "Only operator settings enter through the loaded configuration snapshot."
  (:require [isaac.agenda.disk-space :as space]
            [isaac.agenda.exec-timeouts :as timeouts]
            [isaac.agenda.outbound :as outbound]
            [isaac.foundation.config.loader :as loader]))

(defn- settings [crew]
  (get-in (loader/snapshot "Agenda operator policy") [:crew crew :agenda]))

(defn goal-access [crew]
  (select-keys (settings crew) [:crew-goals :lido-owner :goal-awareness :goal-reviews :investigation-reviews]))

(defn owner-contact [crew] (:owner-contact (settings crew)))

(defn limits [crew]
  (select-keys (settings crew) [:daily :grants]))

(defn observer [crew model]
  (get-in (settings crew) [:observers model]))

(defn current [crew host]
  (if-let [resolve-policy (:policy host)] (resolve-policy) (limits crew)))

(defn investigation [config crew scope]
  (let [routes (outbound/configured-routes (:agenda config) :investigations)
        {:keys [enabled sources exec-timeouts]} (get routes crew)
        builtin? (and (= timeouts/scope scope) (some? exec-timeouts))
        interest (if builtin? exec-timeouts (get sources scope))
        settings (get-in config [:crew crew :agenda])
        grant (get-in settings [:grants interest])
        disk (:disk grant)]
    (when (and (or (nil? disk)
                   (and (not builtin?) (space/valid? disk) (nil? (:analyzer grant))
                        (if (:disposable disk)
                          (and (= #{:read :delete} (:effects grant)) (= #{:delete} (:approval grant)))
                          (= #{:read} (:effects grant)))))
               (true? enabled) (string? interest) (= scope (:scope grant))
               (pos-int? (:limit grant)) (pos-int? (:daily settings)) (set? (:approval grant)))
      (when (or (not builtin?)
                (and (not (contains? sources scope)) (= #{:read} (:effects grant))
                     (nil? (:analyzer grant))))
        {:interest interest :analyzer (:analyzer grant) :timeout-source builtin? :disk-policy disk
         :grants {interest grant} :daily (:daily settings)}))))

(defn matching-source [config crew {:keys [scope interest analyzer timeout-source disk-policy]}]
  (let [current (investigation config crew scope)]
    (when (and (= disk-policy (:disk-policy current)) (= interest (:interest current)) (= analyzer (:analyzer current))
               (= (true? timeout-source) (:timeout-source current))) current)))
