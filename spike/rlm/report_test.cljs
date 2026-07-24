(ns rlm.report-test
  (:require [cljs.test :refer-macros [deftest is]]
            [rlm.report :as report]))

(deftest summarize-computes-verdict-fields
  (let [trials
        [{:completed? true :correct? true
          :iterations [{:code "(a)" :error nil}
                       {:code "(b)" :error "boom"}
                       {:code "(c)" :error nil}]}
         {:completed? true :correct? false
          :iterations [{:code nil :error "no ```clojure block found in reply"}
                       {:code "(d)" :error nil}]}
         {:completed? false :correct? false
          :iterations [{:code "(e)" :error "boom"}]}]
        v (report/summarize trials)]
    (is (= 3 (:n-trials v)))
    (is (= 2 (:completed v)))
    (is (= 1 (:correct v)))
    ;; only iterations that had a code block count toward the clean rate
    (is (= 5 (:code-blocks v)))
    (is (= 3 (:clean-blocks v)))
    (is (= 0.6 (:clean-rate v)))
    (is (= 2 (:trials-with-eval-errors v)))
    (is (= 1 (:trials-with-eval-errors-completed v)))))
