(ns isaac.agenda.progress-fixture
  (:require [isaac.agenda.handoff-fixture :as f]))

(def route {:contact "cordelia" :handle "users/1" :space "spaces/bridge"})

(defn adapters []
  (let [checks (atom []) sends (atom []) reviews (atom [])
        host {:now (constantly f/at)
              :allowed? #(= route %)
              :check! (fn [{:keys [criterion inputs evidence] :as request}]
                        (swap! checks conj request)
                        (case criterion
                          "Stock" :pending
                          "Shortage" (let [difference (- (parse-long (get inputs "passengers"))
                                                         (parse-long (get-in evidence ["Stock" :finding])))]
                                       (if (pos? difference) (str difference " short") "no shortage"))))
              :review! (fn [{:keys [inputs evidence] :as report}]
                         (swap! reviews conj report)
                         (str (get inputs "passengers") " passengers, "
                              (get-in evidence ["Stock" :finding]) " meals, "
                              (get-in evidence ["Shortage" :finding])))
              :send! (fn [to text key]
                       (swap! sends conj [to text key])
                       :sent)}]
    {:checks checks :sends sends :reviews reviews :host host}))
