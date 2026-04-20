(ns cljs-claude.stream
  "Streaming primitives for the Claude Agent SDK."
  (:require [promesa.core :as p]
            [cljs-claude.impl.sdk :as impl]))

(defn stream
  "Streams messages from a query, invoking on-message for each translated message.
   context must contain :query-fn (as returned by cljs-claude.sdk/context).
   Returns a promise that resolves when the stream ends."
  [context on-message prompt]
  (let [{:keys [query-fn]} context]
    (-> (p/do (impl/iterate-messages (query-fn prompt) on-message))
        (p/catch impl/rethrow-normalized))))

(defn stream-all
  "Streams all messages and accumulates them into a vector.
   Returns a promise resolving to the vector of translated messages."
  [context prompt]
  (let [acc (atom [])]
    (-> (stream context (fn [msg] (swap! acc conj msg)) prompt)
        (p/then (fn [_] @acc)))))
