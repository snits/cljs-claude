(ns rlm.main
  "CLI entry for the RLM spike: smoke | trial <seed> | trials."
  (:require [promesa.core :as p]
            [cljs-claude.client :as client]
            [cljs-claude.sdk :as sdk]
            [rlm.driver :as driver]
            [rlm.report :as report]
            [rlm.taskgen :as taskgen]))

(defn chat-text
  "One-shot chat returning just the response text."
  [ctx prompt]
  (-> (client/chat ctx prompt)
      (p/then :result)))

(defn- smoke []
  (-> (chat-text (sdk/context {:model "haiku"}) "Reply with exactly: ok")
      (p/then (fn [text] (println "smoke ok:" text)))
      (p/catch (fn [err]
                 (println "smoke FAILED:" (ex-message err))
                 (js/process.exit 1)))))

(defn- run-live-trial [n seed]
  ;; :tools [] disables the CLI's built-in tools, keeping every call a
  ;; pure single-turn text generation (maxTurns is 1).
  (let [root-ctx (sdk/context {:model "sonnet" :tools []})
        sub-ctx  (sdk/context {:model "haiku" :tools []})
        {:keys [document truth]} (taskgen/generate {:seed seed})]
    (println "trial" n "starting, seed" seed
             "truth" (pr-str truth))
    (-> (driver/run-trial {:document     document
                           :query        taskgen/query
                           :root-chat-fn (fn [text] (chat-text root-ctx text))
                           :llm-fn       (fn [text] (chat-text sub-ctx text))})
        (p/then (fn [{:keys [answer] :as result}]
                  (let [r (assoc result
                                 :seed seed
                                 :truth truth
                                 :correct? (taskgen/correct? truth answer))]
                    (report/write-trial! n r)
                    (println "trial" n
                             "completed?" (:completed? r)
                             "correct?" (:correct? r)
                             "iters" (count (:iterations r))
                             "answer:" (pr-str answer))
                    r))))))

(defn- run-trials []
  (-> (p/loop [n 1 acc []]
        (if (> n 5)
          acc
          (p/let [r (-> (run-live-trial n (+ 41 n))
                        (p/catch
                          (fn [err]
                            (println "trial" n "FAILED:" (ex-message err))
                            {:completed? false :correct? false
                             :iterations [] :error (ex-message err)})))]
            (p/recur (inc n) (conj acc r)))))
      (p/then (fn [trials]
                (let [verdict (report/summarize trials)]
                  (report/write-verdict! verdict)
                  (println "VERDICT:" (pr-str verdict)))))
      (p/catch (fn [err]
                 (println "trials FAILED:" (ex-message err))
                 (js/process.exit 1)))))

(defn -main [& args]
  (js/process.on "unhandledRejection"
                 (fn [reason _promise]
                   (println "unhandled rejection (continuing):" (str reason))))
  (case (first args)
    "smoke"  (smoke)
    "trial"  (-> (run-live-trial 0 (js/parseInt (or (second args) "42")))
                 (p/catch (fn [err]
                            (println "trial FAILED:" (ex-message err))
                            (js/process.exit 1))))
    "trials" (run-trials)
    (println "usage: node out/rlm-spike.js smoke|trial <seed>|trials")))
