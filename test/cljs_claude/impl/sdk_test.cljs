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
