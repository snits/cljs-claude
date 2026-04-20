(ns ^:no-doc cljs-claude.impl.sdk
  "JS/CLJS boundary for the Claude Agent SDK. All JS interop lives here."
  (:require [applied-science.js-interop :as j]
            [promesa.core :as p]
            ["@anthropic-ai/claude-agent-sdk" :as agent-sdk]))

(def ^:private auth-statuses #{401 403})

(defn classify-error
  [js-err]
  (let [status (j/get js-err :status)]
    (cond
      (auth-statuses status) :cljs-claude.error/auth
      (nil? status)          :cljs-claude.error/network
      :else                  :cljs-claude.error/api)))

(defn wrap-error
  [js-err]
  (let [error-type (classify-error js-err)
        status     (j/get js-err :status)
        message    (or (j/get js-err :message) "SDK error")]
    (ex-info message
             {:type      error-type
              :status    status
              :sdk-error js-err})))

(defn rethrow-normalized
  [err]
  (throw (if (instance? ExceptionInfo err)
           err
           (wrap-error err))))

(defn- own-properties
  [js-obj]
  (into {}
        (map (fn [[k v]] [(keyword k) v]))
        (js/Object.entries js-obj)))

(defn translate-message
  [js-msg]
  (let [m (own-properties js-msg)]
    (cond-> (assoc m :type (keyword (:type m)))
      (:subtype m) (assoc :subtype (keyword (:subtype m)))
      (:errors m)  (assoc :errors (vec (:errors m))))))

(defn iterate-messages
  [query on-message]
  (p/create
   (fn [resolve reject]
     (letfn [(step []
               (-> (.next query)
                   (p/then (fn [iter-result]
                             (if (.-done iter-result)
                               (resolve nil)
                               (do (on-message (translate-message (.-value iter-result)))
                                   (step)))))
                   (p/catch reject)))]
       (step)))))

(defn collect-result
  [query]
  (let [result-msg (atom nil)]
    (-> (iterate-messages query
                          (fn [msg]
                            (when (= :result (:type msg))
                              (reset! result-msg msg))))
        (p/then (fn [_]
                  (if-let [r @result-msg]
                    (if (:is_error r)
                      (throw (ex-info (str "SDK error: " (:subtype r))
                                      {:type    :cljs-claude.error/api
                                       :subtype (:subtype r)
                                       :errors  (:errors r)
                                       :result  r}))
                      r)
                    (throw (ex-info "no result message received"
                                    {:type :cljs-claude.error/api}))))))))

(defn build-options
  [{:keys [model api-key]}]
  (cond-> {:maxTurns                        1
           :permissionMode                  "default"
           :allowDangerouslySkipPermissions false}
    model   (assoc :model model)
    api-key (assoc :env (js/Object.assign
                         #js {}
                         js/process.env
                         #js {"ANTHROPIC_API_KEY" api-key}))))

(defn run-query
  [prompt opts]
  (agent-sdk/query #js {:prompt  prompt
                        :options (clj->js (build-options opts))}))

(defn send-fn
  [opts]
  (fn [request]
    (let [prompt (-> request :messages first :content)]
      (-> (p/do (collect-result (run-query prompt opts)))
          (p/catch rethrow-normalized)))))
