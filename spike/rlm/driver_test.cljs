(ns rlm.driver-test
  (:require [cljs.test :refer-macros [deftest is async]]
            [promesa.core :as p]
            [rlm.driver :as driver]))

(defn- scripted
  "Root chat fake: returns canned replies in order, repeating the last."
  [replies]
  (let [i (atom -1)]
    (fn [_prompt]
      (p/resolved (nth replies (swap! i inc) (last replies))))))

(def ^:private fake-llm (fn [_] (p/resolved "irrelevant")))

(deftest happy-path-two-turns
  (async done
    (-> (driver/run-trial
         {:document "doc" :query "q" :llm-fn fake-llm
          :root-chat-fn
          (scripted ["peek:\n```clojure\n(println (count prompt))\n```"
                     "```clojure\n(final! \"Bob: 41\")\n```"])})
        (p/then (fn [{:keys [answer completed? iterations]}]
                  (is completed?)
                  (is (= "Bob: 41" answer))
                  (is (= 2 (count iterations)))
                  (is (= "3\n" (:stdout (first iterations))))
                  (done))))))

(deftest eval-error-fed-back-and-recovered
  (async done
    (-> (driver/run-trial
         {:document "doc" :query "q" :llm-fn fake-llm
          :root-chat-fn
          (scripted ["```clojure\n(this-does-not-exist)\n```"
                     "```clojure\n(final! \"recovered\")\n```"])})
        (p/then (fn [{:keys [answer completed? iterations]}]
                  (is completed?)
                  (is (= "recovered" answer))
                  (is (string? (:error (first iterations))))
                  (done))))))

(deftest reply-without-code-block-nudged
  (async done
    (-> (driver/run-trial
         {:document "doc" :query "q" :llm-fn fake-llm
          :root-chat-fn
          (scripted ["Let me think about this first."
                     "```clojure\n(final! \"ok\")\n```"])})
        (p/then (fn [{:keys [completed? iterations]}]
                  (is completed?)
                  (is (nil? (:code (first iterations))))
                  (is (re-find #"no ```clojure block"
                               (:error (first iterations))))
                  (done))))))

(deftest max-iters-cap
  (async done
    (-> (driver/run-trial
         {:document "doc" :query "q" :llm-fn fake-llm
          :root-chat-fn (scripted ["```clojure\n(+ 1 1)\n```"])})
        (p/then (fn [{:keys [answer completed? iterations]}]
                  (is (not completed?))
                  (is (nil? answer))
                  (is (= driver/max-iters (count iterations)))
                  (done))))))

(deftest oversized-error-truncated
  (async done
    (-> (driver/run-trial
         {:document "doc" :query "q" :llm-fn fake-llm
          :root-chat-fn
          (scripted ["```clojure\n(throw (ex-info (apply str (repeat 3000 \"x\")) {}))\n```"
                     "```clojure\n(final! \"ok\")\n```"])})
        (p/then (fn [{:keys [iterations]}]
                  (let [err (:error (first iterations))]
                    (is (string? err))
                    (is (<= (count err) 2050))
                    (is (re-find #"truncated" err)))
                  (done))))))
