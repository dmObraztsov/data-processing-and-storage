(ns c2)

(defn- cross-off
  "n составное. Каждый простой множитель p, вычеркнувший n,
   следующим вычеркивает n + p."
  [table n factors]
  (reduce (fn [table p]
            (let [m (+ n p)]
              (assoc table m (conj (get table m []) p))))
          (dissoc table n)
          factors))

(defn- sieve
  "table сопоставляет составному числу простые, которые его вычеркнули.
   Если n нет в таблице, оно простое. Кратные p вычеркиваются с p^2:
   меньшее p*k (k < p) уже вычеркнул наименьший простой делитель k."
  [table n]
  (if-let [factors (get table n)]
    (recur (cross-off table n factors) (inc n))
    (lazy-seq
      (cons n
            (sieve (assoc table (* n n) [n])
                   (inc n))))))

(def primes
  "Бесконечная последовательность простых чисел (решето Эратосфена
   без верхней границы): 2, 3, 5, 7, 11, ..."
  (sieve {} 2))
