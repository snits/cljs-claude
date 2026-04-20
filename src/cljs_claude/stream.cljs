(ns cljs-claude.stream
  (:require [promesa.core :as p]
            [cljs-claude.impl.sdk :as sdk]))

(defn stream
  [{:keys [on-message] :as opts} prompt]
  (-> (p/do (sdk/iterate-messages (sdk/run-query prompt opts) on-message))
      (p/catch sdk/rethrow-normalized)))

(defn stream-all
  ([query]
   (let [acc (atom [])]
     (-> (sdk/iterate-messages query (fn [msg] (swap! acc conj msg)))
         (p/then (fn [_] @acc)))))
  ([opts prompt]
   (stream-all (sdk/run-query prompt opts))))
