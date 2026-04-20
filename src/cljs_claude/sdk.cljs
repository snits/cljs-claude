(ns cljs-claude.sdk
  "Public factory for creating context maps used by chat and stream."
  (:require [promesa.core :as p]
            [cljs-claude.impl.sdk :as impl]))

(defn context
  "Creates a context map from opts. The returned map contains:
    :send-fn  — for use with cljs-claude.client/chat
    :query-fn — for use with cljs-claude.stream/stream

   opts may include:
    :model   — model name (e.g. \"haiku\", \"sonnet\")
    :api-key — API key (omit to use environment auth)"
  [opts]
  (let [query-fn (fn [prompt] (impl/run-query prompt opts))]
    {:send-fn  (fn [request]
                 (let [prompt (-> request :messages first :content)]
                   (-> (p/do (impl/collect-result (query-fn prompt)))
                       (p/catch impl/rethrow-normalized))))
     :query-fn query-fn}))
