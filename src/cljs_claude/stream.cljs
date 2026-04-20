(ns cljs-claude.stream
  "Streaming primitives for the Claude Agent SDK."
  (:require [promesa.core :as p]
            [cljs-claude.impl.sdk :as sdk]
            ["@anthropic-ai/claude-agent-sdk" :as agent-sdk]))

(defn iterate-messages
  "Walks an async generator, translating each message and invoking on-message.
  Resolves when the iterator is exhausted."
  [query on-message]
  (p/create
    (fn [resolve reject]
      (letfn [(step []
                (-> (.next query)
                    (p/then (fn [iter-result]
                              (if (.-done iter-result)
                                (resolve nil)
                                (let [msg (sdk/translate-message (.-value iter-result))]
                                  (on-message msg)
                                  (step)))))
                    (p/catch reject)))]
        (step)))))

(defn- build-options
  "Builds a JS-compatible options map from a CLJS opts map."
  [{:keys [model api-key]}]
  (cond-> {:maxTurns                        1
           :permissionMode                  "bypassPermissions"
           :allowDangerouslySkipPermissions true}
    model   (assoc :model model)
    api-key (assoc :env (js/Object.assign
                          #js {}
                          js/process.env
                          #js {"ANTHROPIC_API_KEY" api-key}))))

(defn stream
  "Creates an SDK query from prompt + opts and iterates it, calling :on-message
  for each translated message."
  [{:keys [on-message] :as opts} prompt]
  (-> (p/do (let [q (agent-sdk/query #js {:prompt  prompt
                                          :options (clj->js (build-options opts))})]
              (iterate-messages q on-message)))
      (p/catch (fn [err]
                 (throw (if (instance? ExceptionInfo err)
                          err
                          (sdk/wrap-error err)))))))

(defn stream-all
  "Accumulates all translated messages into a vector.
  Two arities:
    (stream-all query)        — iterates a pre-built async iterator
    (stream-all opts prompt)  — creates an SDK query and iterates it"
  ([query]
   (let [acc (atom [])]
     (-> (iterate-messages query (fn [msg] (swap! acc conj msg)))
         (p/then (fn [_] @acc)))))
  ([opts prompt]
   (let [acc (atom [])]
     (-> (stream (assoc opts :on-message (fn [msg] (swap! acc conj msg)))
                 prompt)
         (p/then (fn [_] @acc))))))
