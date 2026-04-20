(ns ^:no-doc cljs-claude.impl.sdk
  "JS/CLJS boundary for the Claude Agent SDK. All JS interop lives here."
  (:require [applied-science.js-interop :as j]
            [promesa.core :as p]
            ["@anthropic-ai/claude-agent-sdk" :as agent-sdk]))

(defn classify-error
  "Classifies a JS error into one of three buckets:
   :cljs-claude.error/auth    — 401 or 403
   :cljs-claude.error/network — no HTTP status (DNS, timeout, refused)
   :cljs-claude.error/api     — everything else"
  [js-err]
  (let [status (j/get js-err :status)]
    (cond
      (contains? #{401 403} status) :cljs-claude.error/auth
      (nil? status)                 :cljs-claude.error/network
      :else                         :cljs-claude.error/api)))

(defn wrap-error
  "Wraps a JS SDK error as an ex-info with :type, :status, and :sdk-error."
  [js-err]
  (let [error-type (classify-error js-err)
        status     (j/get js-err :status)
        message    (or (j/get js-err :message) "SDK error")]
    (ex-info message
             {:type      error-type
              :status    status
              :sdk-error js-err})))
