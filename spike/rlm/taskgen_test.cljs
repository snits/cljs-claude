(ns rlm.taskgen-test
  (:require [cljs.test :refer-macros [deftest is]]
            [clojure.string :as str]
            [rlm.taskgen :as taskgen]))

(deftest deterministic-for-same-seed
  (is (= (taskgen/generate {:seed 42})
         (taskgen/generate {:seed 42})))
  (is (not= (:document (taskgen/generate {:seed 42}))
            (:document (taskgen/generate {:seed 43})))))

(deftest counts-match-independent-recount
  (let [{:keys [document counts]} (taskgen/generate {})
        lines (str/split-lines document)]
    (doseq [c taskgen/characters]
      (is (= (get counts c)
             (count (filter #(str/includes? % c) lines)))
          (str "count mismatch for " c)))))

(deftest truth-is-unique-argmax
  (let [{:keys [counts truth]} (taskgen/generate {})]
    (is (= (:count truth) (apply max (vals counts))))
    (is (= 1 (count (filter #(= (:count truth) %) (vals counts)))))))

(deftest document-size-in-range
  (let [n (count (:document (taskgen/generate {})))]
    (is (<= 60000 n 140000) (str "document was " n " chars"))))

(deftest correct?-accepts-and-rejects
  (let [truth {:character "Greta" :count 41}]
    (is (taskgen/correct? truth "Greta appears most, in 41 entries."))
    (is (taskgen/correct? truth "The answer is greta with 41 mentions"))
    (is (not (taskgen/correct? truth "Greta appears in 141 entries.")))
    (is (not (taskgen/correct? truth "Bob appears in 41 entries.")))
    (is (not (taskgen/correct? truth nil)))))
