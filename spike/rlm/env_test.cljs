(ns rlm.env-test
  (:require [cljs.test :refer-macros [deftest is async]]
            [promesa.core :as p]
            [rlm.env :as env]))

(defn- fake-llm [reply]
  (fn [_text] (p/resolved reply)))

(deftest prompt-is-visible-and-stdout-captured
  (async done
    (let [e (env/make-env {:document "hello world" :llm-fn (fake-llm "x")})]
      (-> (env/eval-code e "(println (count prompt))")
          (p/then (fn [{:keys [stdout error]}]
                    (is (nil? error))
                    (is (= "11\n" stdout))
                    (done)))))))

(deftest plain-value-returned
  (async done
    (let [e (env/make-env {:document "d" :llm-fn (fake-llm "x")})]
      (-> (env/eval-code e "(+ 1 2)")
          (p/then (fn [{:keys [value error]}]
                    (is (nil? error))
                    (is (= 3 value))
                    (done)))))))

(deftest defs-persist-across-evals
  (async done
    (let [e (env/make-env {:document "d" :llm-fn (fake-llm "x")})]
      (-> (env/eval-code e "(def forty 40)")
          (p/then (fn [_] (env/eval-code e "(+ forty 2)")))
          (p/then (fn [{:keys [value]}]
                    (is (= 42 value))
                    (done)))))))

(deftest promise-last-expression-awaited-and-store-works
  (async done
    (let [e (env/make-env {:document "d" :llm-fn (fake-llm "sub-answer")})]
      (-> (env/eval-code e
            "(require '[promesa.core :as p])\n(p/then (llm \"q\") (fn [r] (store! :r r)))")
          (p/then (fn [{:keys [error]}]
                    (is (nil? error))
                    (env/eval-code e "(fetch :r)")))
          (p/then (fn [{:keys [value]}]
                    (is (= "sub-answer" value))
                    (done)))))))

(deftest eval-error-reported-not-thrown
  (async done
    (let [e (env/make-env {:document "d" :llm-fn (fake-llm "x")})]
      (-> (env/eval-code e "(this-does-not-exist)")
          (p/then (fn [{:keys [error]}]
                    (is (string? error))
                    (is (re-find #"(?i)unable to resolve" error))
                    (done)))))))

(deftest rejected-llm-promise-becomes-error
  (async done
    (let [e (env/make-env {:document "d"
                           :llm-fn (fn [_] (p/rejected (ex-info "boom" {})))})]
      (-> (env/eval-code e "(llm \"q\")")
          (p/then (fn [{:keys [error]}]
                    (is (string? error))
                    (is (re-find #"boom" error))
                    (done)))))))

(deftest final!-sets-final
  (async done
    (let [e (env/make-env {:document "d" :llm-fn (fake-llm "x")})]
      (is (nil? (env/final e)))
      (-> (env/eval-code e "(final! \"the answer\")")
          (p/then (fn [_]
                    (is (= "the answer" (env/final e)))
                    (done)))))))
