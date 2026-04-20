(ns cljs-claude.impl.sdk-test
  (:require [cljs.test :refer-macros [deftest is async]]
            [promesa.core :as p]
            [cljs-claude.test-util :refer [fake-query]]
            [cljs-claude.impl.sdk :as impl]
            [cljs-claude.sdk :as sdk]
            [cljs-claude.client :as client]))

(deftest classify-error-auth-401
  (is (= :cljs-claude.error/auth
         (impl/classify-error #js {:status 401}))))

(deftest classify-error-auth-403
  (is (= :cljs-claude.error/auth
         (impl/classify-error #js {:status 403}))))

(deftest classify-error-network-no-status
  (is (= :cljs-claude.error/network
         (impl/classify-error (js/Error. "ECONNREFUSED")))))

(deftest classify-error-api-500
  (is (= :cljs-claude.error/api
         (impl/classify-error #js {:status 500}))))

(deftest classify-error-api-429
  (is (= :cljs-claude.error/api
         (impl/classify-error #js {:status 429}))))

(deftest wrap-error-auth-shape
  (let [js-err  #js {:status 401 :message "Unauthorized"}
        wrapped (impl/wrap-error js-err)]
    (is (instance? ExceptionInfo wrapped))
    (is (= :cljs-claude.error/auth (:type (ex-data wrapped))))
    (is (= 401 (:status (ex-data wrapped))))
    (is (= js-err (:sdk-error (ex-data wrapped))))))

(deftest wrap-error-network-shape
  (let [js-err  (js/Error. "ECONNREFUSED")
        wrapped (impl/wrap-error js-err)]
    (is (instance? ExceptionInfo wrapped))
    (is (= :cljs-claude.error/network (:type (ex-data wrapped))))
    (is (nil? (:status (ex-data wrapped))))
    (is (= js-err (:sdk-error (ex-data wrapped))))))

(deftest wrap-error-api-shape
  (let [js-err  #js {:status 500 :message "Internal error"}
        wrapped (impl/wrap-error js-err)]
    (is (instance? ExceptionInfo wrapped))
    (is (= :cljs-claude.error/api (:type (ex-data wrapped))))
    (is (= 500 (:status (ex-data wrapped))))
    (is (= js-err (:sdk-error (ex-data wrapped))))))

(deftest wrap-error-missing-message-fallback
  (let [js-err  #js {:status 500}
        wrapped (impl/wrap-error js-err)]
    (is (= "SDK error" (ex-message wrapped)))))

(deftest translate-message-assistant
  (let [js-msg #js {:type "assistant"
                    :session_id "sess-1"
                    :message #js {:role "assistant"
                                  :content #js [#js {:type "text" :text "hello"}]}}
        result (impl/translate-message js-msg)]
    (is (= :assistant (:type result)))
    (is (map? result))
    (is (= "sess-1" (:session_id result)))))

(deftest translate-message-result-success
  (let [js-msg #js {:type "result"
                    :subtype "success"
                    :result "the answer"
                    :total_cost_usd 0.001
                    :is_error false
                    :num_turns 1}
        result (impl/translate-message js-msg)]
    (is (= :result (:type result)))
    (is (= :success (:subtype result)))
    (is (= "the answer" (:result result)))
    (is (= 0.001 (:total_cost_usd result)))))

(deftest translate-message-result-error
  (let [js-msg #js {:type "result"
                    :subtype "error_max_turns"
                    :is_error true
                    :errors #js ["too many turns"]}
        result (impl/translate-message js-msg)]
    (is (= :result (:type result)))
    (is (= :error_max_turns (:subtype result)))
    (is (true? (:is_error result)))))

(deftest translate-message-system
  (let [js-msg #js {:type "system"
                    :subtype "init"
                    :session_id "sess-1"
                    :model "claude-haiku-4-5-20251001"}
        result (impl/translate-message js-msg)]
    (is (= :system (:type result)))
    (is (= :init (:subtype result)))
    (is (= "claude-haiku-4-5-20251001" (:model result)))))

(deftest collect-result-success
  (async done
    (let [msgs [#js {:type "system" :subtype "init" :session_id "s1"}
                #js {:type "assistant" :session_id "s1"
                     :message #js {:role "assistant"
                                   :content #js [#js {:type "text" :text "hi"}]}}
                #js {:type "result" :subtype "success" :result "hi"
                     :is_error false :num_turns 1 :total_cost_usd 0.001}]
          q (fake-query msgs)]
      (-> (impl/collect-result q)
          (p/then (fn [result]
                    (is (= :result (:type result)))
                    (is (= :success (:subtype result)))
                    (is (= "hi" (:result result)))
                    (done)))
          (p/catch (fn [err]
                     (is false (str "unexpected rejection: " err))
                     (done)))))))

(deftest collect-result-error-subtype
  (async done
    (let [msgs [#js {:type "system" :subtype "init" :session_id "s1"}
                #js {:type "result" :subtype "error_max_turns"
                     :is_error true :num_turns 10
                     :errors #js ["too many turns"]}]
          q (fake-query msgs)]
      (-> (impl/collect-result q)
          (p/then (fn [_]
                    (is false "should have rejected for error result")
                    (done)))
          (p/catch (fn [err]
                     (is (= :cljs-claude.error/api (:type (ex-data err))))
                     (is (= :error_max_turns (:subtype (ex-data err))))
                     (done)))))))

(deftest collect-result-no-result-message
  (async done
    (let [msgs [#js {:type "system" :subtype "init" :session_id "s1"}]
          q (fake-query msgs)]
      (-> (impl/collect-result q)
          (p/then (fn [_]
                    (is false "should have rejected when no result message")
                    (done)))
          (p/catch (fn [err]
                     (is (= :cljs-claude.error/api (:type (ex-data err))))
                     (done)))))))

(deftest build-options-defaults
  (let [opts (impl/build-options {})]
    (is (= 1 (:maxTurns opts)))
    (is (= "default" (:permissionMode opts)))
    (is (false? (:allowDangerouslySkipPermissions opts)))))

(deftest build-options-passthrough-overrides-defaults
  (let [opts (impl/build-options {:maxTurns 20
                                  :permissionMode "default"
                                  :tools ["Bash" "Read"]})]
    (is (= 20 (:maxTurns opts)))
    (is (= "default" (:permissionMode opts)))
    (is (= ["Bash" "Read"] (:tools opts)))
    (is (false? (:allowDangerouslySkipPermissions opts)))))

(deftest build-options-passthrough-with-model
  (let [opts (impl/build-options {:model "sonnet" :maxTurns 10})]
    (is (= "sonnet" (:model opts)))
    (is (= 10 (:maxTurns opts)))))

(deftest build-options-passthrough-system-prompt
  (let [opts (impl/build-options {:systemPrompt "You are a kernel debugger."
                                  :maxTurns 15
                                  :allowedTools ["Bash(*)"]})]
    (is (= "You are a kernel debugger." (:systemPrompt opts)))
    (is (= 15 (:maxTurns opts)))
    (is (= ["Bash(*)"] (:allowedTools opts)))))

(deftest context-returns-send-fn
  (let [ctx (sdk/context {})]
    (is (fn? (:send-fn ctx)))))

(deftest context-returns-query-fn
  (let [ctx (sdk/context {})]
    (is (fn? (:query-fn ctx)))))

(deftest context-accepts-model-option
  (let [ctx (sdk/context {:model "haiku"})]
    (is (fn? (:send-fn ctx)))
    (is (fn? (:query-fn ctx)))))

(deftest ^:integration context-live-chat
  (async done
    (let [ctx (sdk/context {:model "haiku"})]
      (-> (client/chat ctx "Reply with exactly the word 'pong'. Nothing else.")
          (p/then (fn [result]
                    (is (= :result (:type result)))
                    (is (= :success (:subtype result)))
                    (is (string? (:result result)))
                    (done)))
          (p/catch (fn [err]
                     (is false (str "live call failed: "
                                    (or (ex-message err) err)))
                     (done)))))))
