(ns c1)

(defn strings-no-adjacent-equals
  [alphabet n]
  (if (< n 1)
    ()
    (reduce
      (fn [strings _]
        (reduce
          (fn [acc s]
            (let [prev (str (last s))]
              (concat acc
                      (map #(str s %)
                           (remove #(= % prev) alphabet)))))
          ()
          strings))
      alphabet
      (range (dec n)))))
