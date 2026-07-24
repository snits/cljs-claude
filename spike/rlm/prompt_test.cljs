(ns rlm.prompt-test
  (:require [cljs.test :refer-macros [deftest is]]
            [clojure.string :as str]
            [rlm.prompt :as prompt]))

(deftest first-turn-has-metadata-no-history
  (let [r (prompt/render {:document "abcdef" :query "How many x?" :history []})]
    (is (str/includes? r "How many x?"))
    (is (str/includes? r "6 chars"))
    (is (str/includes? r "abcdef"))
    (is (str/includes? r "first turn"))))

(deftest history-turns-rendered-with-error-and-stdout
  (let [r (prompt/render
           {:document "abcdef" :query "q"
            :history [{:code "(+ 1 2)" :value "3" :stdout "hi\n" :error nil}
                      {:code "(boom" :value nil :stdout ""
                       :error "EOF while reading"}]})]
    (is (str/includes? r "(+ 1 2)"))
    (is (str/includes? r "value: 3"))
    (is (str/includes? r "hi\n"))
    (is (str/includes? r "ERROR: EOF while reading"))))

(deftest no-code-turn-rendered
  (let [r (prompt/render
           {:document "abcdef" :query "q"
            :history [{:code nil :response "I will think about it."
                       :error "no ```clojure block found in reply"}]})]
    (is (str/includes? r "no ```clojure block"))))
