(ns rlm.env
  "The RLM environment: an SCI context holding the document as `prompt`,
   with injected sub-LM access and cross-turn persistence. Print capture
   is installed globally on SCI's print vars because async callbacks
   outlive any per-eval binding scope — one env at a time, trials run
   sequentially."
  (:require [promesa.core :as p]
            [sci.core :as sci]
            [sci.configs.funcool.promesa :as promesa-config]))

(defn make-env
  "Creates the environment. llm-fn: string -> promise of string."
  [{:keys [document llm-fn]}]
  (let [state  (atom {:final nil :store {}})
        stdout (atom "")
        ctx    (-> (sci/init
                    {:namespaces
                     {'user {'prompt document
                             'llm    llm-fn
                             'store! (fn [k v]
                                       (swap! state assoc-in [:store k] v)
                                       k)
                             'fetch  (fn [k] (get-in @state [:store k]))
                             'final! (fn [answer]
                                       (swap! state assoc :final (str answer))
                                       :final-set)}}})
                   ;; the promesa config exposes `namespaces`, not `config`
                   (sci/merge-opts {:namespaces promesa-config/namespaces}))]
    (sci/alter-var-root sci/print-fn
                        (constantly (fn [s] (swap! stdout str s))))
    (sci/alter-var-root sci/print-newline (constantly true))
    {:ctx ctx :state state :stdout stdout}))

(defn eval-code
  "Evaluates code in the env. Resolves to {:value v :stdout s :error msg}.
   A thenable last-expression value is awaited (p/do flattens it); both
   sync eval throws and rejected promises land in :error."
  [{:keys [ctx stdout]}
   code]
  (reset! stdout "")
  (-> (p/do (sci/eval-string* ctx code))
      (p/then (fn [v] {:value v :stdout @stdout :error nil}))
      (p/catch (fn [e]
                 {:value  nil
                  :stdout @stdout
                  :error  (or (ex-message e) (str e))}))))

(defn final
  "The answer set via (final! ...), or nil."
  [{:keys [state]}]
  (:final @state))
