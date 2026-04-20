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

(defn- own-properties
  "Shallow-converts a JS object's own-enumerable properties to a CLJS map
  with keyword keys. Values are left as-is (JS objects stay as JS objects).
  Safe for class instances — uses Object.entries, not js->clj."
  [js-obj]
  (into {}
        (map (fn [[k v]] [(keyword k) v]))
        (js/Object.entries js-obj)))

(defn translate-message
  "Translates a JS SDK message to a CLJS map.
  Shallow-converts own-enumerable properties; :type and :subtype are keywordized.
  Nested JS objects (e.g. :message, :usage) remain as JS values — consumers
  access them via j/get or convert selectively."
  [js-msg]
  (let [m (own-properties js-msg)]
    (cond-> (assoc m :type (keyword (:type m)))
      (:subtype m) (assoc :subtype (keyword (:subtype m)))
      (:errors m)  (assoc :errors (vec (:errors m))))))

(defn collect-result
  "Iterates an async generator (the SDK's Query object), translating each
  message. Resolves with the success result map or rejects with an ex-info
  for error results or missing result messages."
  [query]
  (p/create
    (fn [resolve reject]
      (letfn [(step []
                (-> (.next query)
                    (p/then (fn [iter-result]
                              (if (.-done iter-result)
                                (reject (ex-info "no result message received"
                                                 {:type :cljs-claude.error/api}))
                                (let [msg (translate-message (.-value iter-result))]
                                  (if (= :result (:type msg))
                                    (if (:is_error msg)
                                      (reject (ex-info (str "SDK error: " (:subtype msg))
                                                       {:type    :cljs-claude.error/api
                                                        :subtype (:subtype msg)
                                                        :errors  (:errors msg)
                                                        :result  msg}))
                                      (resolve msg))
                                    (step))))))
                    (p/catch reject)))]
        (step)))))

(defn send-fn
  "Factory that returns a chat-compatible function wrapping the SDK's query().
  Accepts an options map with optional :api-key and :model keys."
  [{:keys [api-key model]}]
  (fn [request]
    (let [prompt  (-> request :messages first :content)
          options (cond-> {:maxTurns                        1
                           :permissionMode                  "default"
                           :allowDangerouslySkipPermissions false}
                   model   (assoc :model model)
                   api-key (assoc :env (js/Object.assign
                                         #js {}
                                         js/process.env
                                         #js {"ANTHROPIC_API_KEY" api-key})))]
      (-> (p/do (let [q (agent-sdk/query #js {:prompt  prompt
                                              :options (clj->js options)})]
                  (collect-result q)))
          (p/catch (fn [err]
                     (throw (if (instance? ExceptionInfo err)
                              err
                              (wrap-error err)))))))))
