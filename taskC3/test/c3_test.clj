(ns c3-test
  (:require [clojure.test :refer [deftest is]]
            [c3 :refer [parallel-filter]]))

(deftest finite-input
  (doseq [xs [[] [1] [1 2 3 2 4 5 6] (range 200)]
          pred [even? odd? (constantly true) (constantly false)]]
    (is (= (filter pred xs) (parallel-filter pred 3 2 xs))))
  (is (= [nil false 0] (parallel-filter (constantly true) [nil false 0]))))

(deftest infinite-input
  (is (= (take 100 (filter odd? (range)))
         (take 100 (parallel-filter odd? (range)))))
  (is (= 10000 (first (parallel-filter #(>= % 10000) 10 3 (range))))))

(deftest bounded-laziness
  (let [reads (atom 0)
        xs (map #(do (swap! reads inc) %) (iterate inc 0))
        result (parallel-filter even? 5 2 xs)]
    (is (zero? @reads))
    (is (= 0 (first result)))
    (is (<= @reads 11))))

(deftest concurrent-blocks
  (let [started (java.util.concurrent.CountDownLatch. 2)
        pred (fn [x]
               (when (even? x)
                 (.countDown started)
                 (.await started 2 java.util.concurrent.TimeUnit/SECONDS))
               (zero? (.getCount started)))]
    (is (= [0 1 2 3] (parallel-filter pred 2 2 (range 4))))))

(deftest invalid-settings
  (doseq [[size workers] [[0 2] [2 -1]]]
    (is (thrown? IllegalArgumentException (parallel-filter odd? size workers [])))))
