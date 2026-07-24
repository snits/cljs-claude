(ns rlm.main
  "CLI entry for the RLM spike: smoke | trial <seed> | trials."
  (:require [promesa.core :as p]
            [cljs-claude.client :as client]
            [cljs-claude.sdk :as sdk]))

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

(defn -main [& args]
  (case (first args)
    "smoke" (smoke)
    (println "usage: node out/rlm-spike.js smoke|trial <seed>|trials")))
