(ns rlm.util-test
  (:require [cljs.test :refer-macros [deftest is]]
            [clojure.string :as str]
            [rlm.util :as util]))

(deftest extracts-single-block
  (is (= "(+ 1 2)\n"
         (util/extract-code-block
          "Here is my plan.\n```clojure\n(+ 1 2)\n```\nDone."))))

(deftest extracts-last-of-multiple-blocks
  (is (= "(second)\n"
         (util/extract-code-block
          "```clojure\n(first)\n```\ntext\n```clojure\n(second)\n```"))))

(deftest multiline-block-preserved
  (is (= "(def x 1)\n(println\n  x)\n"
         (util/extract-code-block
          "```clojure\n(def x 1)\n(println\n  x)\n```"))))

(deftest nil-when-no-clojure-block
  (is (nil? (util/extract-code-block "no code here")))
  (is (nil? (util/extract-code-block "```python\nprint(1)\n```"))))

(deftest truncate-short-string-unchanged
  (is (= "abc" (util/truncate "abc" 10))))

(deftest truncate-long-string-marked
  (let [t (util/truncate (apply str (repeat 100 "x")) 10)]
    (is (str/starts-with? t "xxxxxxxxxx\n... [truncated 90 chars]"))))
