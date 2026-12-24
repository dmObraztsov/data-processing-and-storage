(ns c2-test
  (:require [clojure.test :refer [deftest is testing]]
            [c2 :refer [primes]]))

(defn- trial-prime?
  "Независимая проверка делимостью, не решето."
  [n]
  (and (> n 1)
       (not-any? #(zero? (rem n %))
                 (take-while #(<= (* % %) n) (iterate inc 2)))))

(deftest first-primes
  (is (= [2 3 5 7 11 13 17 19 23 29]
         (take 10 primes))))

(deftest matches-trial-division
  (doseq [limit [100 1000 2000]]
    (testing (str "primes below " limit)
      (is (= (filter trial-prime? (range 2 limit))
             (take-while #(< % limit) primes))))))

(deftest known-indices
  (testing "1-based index, so (nth primes (dec k)) is the k-th prime"
    (is (= 2 (nth primes 0)))
    (is (= 29 (nth primes 9)))
    (is (= 97 (nth primes 24)))
    (is (= 541 (nth primes 99)))
    (is (= 7919 (nth primes 999)))))

(deftest strictly-increasing-and-prime
  (let [xs (take 300 primes)]
    (is (every? trial-prime? xs))
    (is (every? #(apply < %) (partition 2 1 xs)))
    (is (= [2] (filter even? xs)))))

(deftest no-finite-cap
  (testing "further terms stay prime past a fixed bound"
    (is (every? trial-prime? (take 30 (drop 1000 primes))))
    (is (< 7919 (nth primes 1000)))))
