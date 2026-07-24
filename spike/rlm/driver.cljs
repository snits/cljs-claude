(ns rlm.driver
  "The RLM loop: render transcript -> root model -> extract code ->
   eval in the SCI env -> feed truncated results back -> until final!
   or the iteration cap."
  (:require [promesa.core :as p]
            [rlm.env :as env]
            [rlm.prompt :as prompt]
            [rlm.util :as util]))

(def max-iters 12)
(def output-limit 2000)

(defn run-trial
  "Runs one RLM trial. root-chat-fn: string -> promise of reply text.
   llm-fn: string -> promise of sub-answer text. Resolves to
   {:answer string-or-nil :iterations [entry ...] :completed? bool}."
  [{:keys [document query root-chat-fn llm-fn]}]
  (let [e (env/make-env {:document document :llm-fn llm-fn})]
    (p/loop [history [] i 1]
      (if (> i max-iters)
        {:answer     (env/final e)
         :iterations history
         :completed? (some? (env/final e))}
        (p/let [reply (root-chat-fn (prompt/render {:document document
                                                    :query    query
                                                    :history  history}))
                code  (util/extract-code-block reply)]
          (if (nil? code)
            (p/recur (conj history
                           {:code     nil
                            :response (util/truncate reply output-limit)
                            :error    "no ```clojure block found in reply"})
                     (inc i))
            (p/let [{:keys [value stdout error]} (env/eval-code e code)]
              (let [history' (conj history
                                   {:code   code
                                    :value  (util/truncate (pr-str value)
                                                           output-limit)
                                    :stdout (util/truncate stdout output-limit)
                                    :error  (some-> error
                                                    (util/truncate output-limit))})]
                (if (env/final e)
                  {:answer     (env/final e)
                   :iterations history'
                   :completed? true}
                  (p/recur history' (inc i)))))))))))
