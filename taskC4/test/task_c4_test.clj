(ns task-c4-test
  (:require [clojure.test :refer [deftest is]]
            [task-c4 :as t]))

(deftest shared-ore
  (let [out (t/storage "Product" 0)
        a (t/factory 1 0 out "Ore" 4)
        b (t/factory 1 0 out "Ore" 10)
        ore (t/storage "Ore" 0 a b)]
    (send (:worker ore) t/supply-msg 2)
    (is (await-for 2000 (:worker ore)))
    (is (await-for 2000 (:worker a) (:worker b)))
    (is (every? #(nil? (agent-error (:worker %))) [a b]))
    (is (= 0 @(:storage ore)))
    (is (= [0 2] (sort (map #(get-in @(:worker %) [:buffer "Ore"]) [a b]))))))

(deftest production-cycle
  (let [out (t/storage "Clock" 0)
        worker (:worker (t/factory 2 0 out "Lumber" 5 "Gears" 10))
        wood (atom 7)
        gears (atom 12)]
    (send worker t/notify-msg "Lumber" wood 7)
    (send worker t/notify-msg "Gears" gears 8)
    (is (await-for 2000 worker))
    (is (= {"Lumber" 5 "Gears" 8} (:buffer @worker)))
    (is (zero? @(:storage out)))
    (send worker t/notify-msg "Gears" gears 4)
    (is (await-for 2000 worker))
    (is (await-for 2000 (:worker out)))
    (is (= {"Lumber" 0 "Gears" 0} (:buffer @worker)))
    (is (= [2 2 2] [@wood @gears @(:storage out)]))))
