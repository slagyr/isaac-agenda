(ns isaac.agenda.wakes-spec
  (:require
    [isaac.agenda.wakes :as sut]
    [isaac.agenda.capture-fixture :as f]
    [isaac.agenda.commitments :as c]
    [isaac.foundation.fs :as fs]
    [isaac.foundation.nexus :as nexus]
    [speclj.core :refer [around describe it should= should-throw]]))

(describe "wakes"
  (around [it]
    (nexus/-with-nexus {:root "/ship" :fs (fs/mem-fs)}
      (it)))

  (it "requires a known source, suppresses expiry, checks audience on retries and surfaces lateness"
    (f/install! (fs/instance) "/ship")
    (let [id (:result (f/call! f/request f/host))
          at "2030-05-14T16:00:00Z" clock (atom at)
          host {:now #(deref clock) :sources #{:clock} :allowed? (constantly true)}
          plan {:id id :revision 2 :source :clock :at at :review-at at}
          calls (atom [])]
      (c/edit! "engineer" {:id id :revision 1 :op :revise :due-at at :trigger-at at
                           :useful-until "2030-05-14T18:00:00Z"}
               {:now at :agreement (:recipient (c/find! "engineer" id))})
      (should-throw Exception (sut/register! "engineer" (assoc plan :source :calls) host))
      (sut/register! "engineer" plan host)
      (should= true (:review? (sut/status "engineer" id host)))
      (should= :retry (sut/send! "engineer" id (assoc host :send! (fn [_ k] (swap! calls conj k) :retry))))
      (should-throw Exception (sut/send! "engineer" id (assoc host :allowed? (constantly false))))
      (reset! clock "2030-05-14T17:00:00Z")
      (should= true (:overdue? (sut/status "engineer" id host)))
      (reset! clock "2030-05-14T18:00:00Z")
      (should= :expired (sut/send! "engineer" id host))
      (should= :expired (:state (c/find! "engineer" id)))
      (should= 1 (count @calls))))
  (it "reuses the idempotency key on a confirmed safe retry"
    (f/install! (fs/instance) "/ship")
    (let [id (:result (f/call! f/request f/host)) keys-used (atom [])
          at "2030-05-14T16:00:00Z"
          host {:now (constantly at) :sources #{:clock} :allowed? (constantly true)
                :send! (fn [_ k] (if (= 1 (count (swap! keys-used conj k))) :retry :sent))}]
      (sut/register! "engineer" {:id id :revision 1 :source :clock :at at :review-at at} host)
      (should= :retry (sut/send! "engineer" id host))
      (should= :sent (sut/send! "engineer" id host))
      (should= :kept (sut/send! "engineer" id host))
      (should= 2 (count @keys-used))
      (should= 1 (count (distinct @keys-used))))))
