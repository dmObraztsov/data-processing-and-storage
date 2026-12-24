(ns c3)

(defn parallel-filter
  ([pred coll]
   (parallel-filter pred 64 4 coll))
  ([pred block-size workers coll]
   (when-not (and (pos-int? block-size) (pos-int? workers))
     (throw (IllegalArgumentException. "block-size and workers must be positive")))
   (letfn [(fill [queue blocks]
             (if (and (< (count queue) workers) (seq blocks))
               (let [block (vec (first blocks))]
                 (recur (conj queue (future (filterv pred block))) (rest blocks)))
               [queue blocks]))
           (results [queue blocks]
             (lazy-seq
               (loop [queue queue, blocks blocks]
                 (let [[pending remaining] (fill queue blocks)]
                   (when (seq pending)
                     (let [matches @(peek pending)
                           tail (pop pending)]
                       (if (seq matches)
                         (concat matches (results tail remaining))
                         (recur tail remaining))))))))]
     (results clojure.lang.PersistentQueue/EMPTY (partition-all block-size coll)))))

(defn benchmark []
  (let [slow-even? (fn [x] (Thread/sleep 5) (even? x))
        data (range 400)]
    (println "filter")
    (let [expected (time (vec (filter slow-even? data)))]
      (println "parallel-filter (4 workers, 20 items per block)")
      (= expected (time (vec (parallel-filter slow-even? 20 4 data)))))))
