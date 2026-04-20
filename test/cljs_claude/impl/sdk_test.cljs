(ns cljs-claude.impl.sdk-test
  (:require [cljs.test :refer-macros [deftest is]]
            [cljs-claude.impl.sdk :as sdk]))

(deftest classify-error-auth-401
  (is (= :cljs-claude.error/auth
         (sdk/classify-error #js {:status 401}))))

(deftest classify-error-auth-403
  (is (= :cljs-claude.error/auth
         (sdk/classify-error #js {:status 403}))))

(deftest classify-error-network-no-status
  (is (= :cljs-claude.error/network
         (sdk/classify-error (js/Error. "ECONNREFUSED")))))

(deftest classify-error-api-500
  (is (= :cljs-claude.error/api
         (sdk/classify-error #js {:status 500}))))

(deftest classify-error-api-429
  (is (= :cljs-claude.error/api
         (sdk/classify-error #js {:status 429}))))

(deftest wrap-error-auth-shape
  (let [js-err  #js {:status 401 :message "Unauthorized"}
        wrapped (sdk/wrap-error js-err)]
    (is (instance? ExceptionInfo wrapped))
    (is (= :cljs-claude.error/auth (:type (ex-data wrapped))))
    (is (= 401 (:status (ex-data wrapped))))
    (is (= js-err (:sdk-error (ex-data wrapped))))))

(deftest wrap-error-network-shape
  (let [js-err  (js/Error. "ECONNREFUSED")
        wrapped (sdk/wrap-error js-err)]
    (is (instance? ExceptionInfo wrapped))
    (is (= :cljs-claude.error/network (:type (ex-data wrapped))))
    (is (nil? (:status (ex-data wrapped))))
    (is (= js-err (:sdk-error (ex-data wrapped))))))

(deftest wrap-error-api-shape
  (let [js-err  #js {:status 500 :message "Internal error"}
        wrapped (sdk/wrap-error js-err)]
    (is (instance? ExceptionInfo wrapped))
    (is (= :cljs-claude.error/api (:type (ex-data wrapped))))
    (is (= 500 (:status (ex-data wrapped))))
    (is (= js-err (:sdk-error (ex-data wrapped))))))

(deftest wrap-error-missing-message-fallback
  (let [js-err  #js {:status 500}
        wrapped (sdk/wrap-error js-err)]
    (is (= "SDK error" (ex-message wrapped)))))

(deftest translate-message-assistant
  (let [js-msg #js {:type "assistant"
                    :session_id "sess-1"
                    :message #js {:role "assistant"
                                  :content #js [#js {:type "text" :text "hello"}]}}
        result (sdk/translate-message js-msg)]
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
        result (sdk/translate-message js-msg)]
    (is (= :result (:type result)))
    (is (= :success (:subtype result)))
    (is (= "the answer" (:result result)))
    (is (= 0.001 (:total_cost_usd result)))))

(deftest translate-message-result-error
  (let [js-msg #js {:type "result"
                    :subtype "error_max_turns"
                    :is_error true
                    :errors #js ["too many turns"]}
        result (sdk/translate-message js-msg)]
    (is (= :result (:type result)))
    (is (= :error_max_turns (:subtype result)))
    (is (true? (:is_error result)))))

(deftest translate-message-system
  (let [js-msg #js {:type "system"
                    :subtype "init"
                    :session_id "sess-1"
                    :model "claude-haiku-4-5-20251001"}
        result (sdk/translate-message js-msg)]
    (is (= :system (:type result)))
    (is (= :init (:subtype result)))
    (is (= "claude-haiku-4-5-20251001" (:model result)))))
