(ns cljs-claude.stream-test
  (:require [cljs.test :refer-macros [deftest is async]]
            [promesa.core :as p]
            [cljs-claude.impl.sdk :as impl]
            [cljs-claude.sdk :as sdk]
            [cljs-claude.stream :as stream]
            [cljs-claude.test-util :refer [fake-query]]))

(deftest iterate-messages-invokes-callback
  (async done
    (let [received (atom [])
          msgs     [#js {:type "system" :subtype "init" :session_id "s1"}
                    #js {:type "assistant" :session_id "s1"
                         :message #js {:role "assistant"}}
                    #js {:type "result" :subtype "success" :result "hi"
                         :is_error false :num_turns 1}]]
      (-> (impl/iterate-messages (fake-query msgs)
                                 (fn [msg] (swap! received conj msg)))
          (p/then (fn [_]
                    (is (= 3 (count @received)))
                    (is (= :system (:type (first @received))))
                    (is (= :result (:type (last @received))))
                    (done)))
          (p/catch (fn [err]
                     (is false (str "unexpected: " err))
                     (done)))))))

(deftest iterate-messages-empty-iterator
  (async done
    (-> (impl/iterate-messages (fake-query [])
                               (fn [_msg]))
        (p/then (fn [_]
                  (is true "should resolve for empty iterator")
                  (done)))
        (p/catch (fn [err]
                   (is false (str "unexpected: " err))
                   (done))))))

(deftest stream-with-fake-query-fn
  (async done
    (let [received (atom [])
          msgs     [#js {:type "system" :subtype "init" :session_id "s1"}
                    #js {:type "assistant" :session_id "s1"
                         :message #js {:role "assistant"}}
                    #js {:type "result" :subtype "success" :result "hi"
                         :is_error false :num_turns 1}]
          ctx      {:query-fn (fn [_prompt] (fake-query msgs))}]
      (-> (stream/stream ctx (fn [msg] (swap! received conj msg)) "hello")
          (p/then (fn [_]
                    (is (= 3 (count @received)))
                    (is (= :system (:type (first @received))))
                    (is (= :result (:type (last @received))))
                    (done)))
          (p/catch (fn [err]
                     (is false (str "unexpected: " err))
                     (done)))))))

(deftest stream-all-with-fake-query-fn
  (async done
    (let [msgs [#js {:type "system" :subtype "init" :session_id "s1"}
                #js {:type "assistant" :session_id "s1"
                     :message #js {:role "assistant"}}
                #js {:type "result" :subtype "success" :result "hi"
                     :is_error false :num_turns 1}]
          ctx  {:query-fn (fn [_prompt] (fake-query msgs))}]
      (-> (stream/stream-all ctx "hello")
          (p/then (fn [messages]
                    (is (= 3 (count messages)))
                    (is (= :system (:type (first messages))))
                    (is (= :result (:type (last messages))))
                    (done)))
          (p/catch (fn [err]
                     (is false (str "unexpected: " err))
                     (done)))))))

(deftest stream-all-empty-via-fake-query-fn
  (async done
    (let [ctx {:query-fn (fn [_prompt] (fake-query []))}]
      (-> (stream/stream-all ctx "hello")
          (p/then (fn [messages]
                    (is (= [] messages))
                    (done)))
          (p/catch (fn [err]
                     (is false (str "unexpected: " err))
                     (done)))))))

(deftest ^:integration stream-live-haiku
  (async done
    (let [received (atom [])
          ctx      (sdk/context {:model "haiku"})]
      (-> (stream/stream ctx (fn [msg] (swap! received conj msg))
                         "Reply with exactly 'pong'.")
          (p/then (fn [_]
                    (is (pos? (count @received))
                        "should have received at least one message")
                    (is (some #(= :result (:type %)) @received)
                        "should include a result message")
                    (done)))
          (p/catch (fn [err]
                     (is false (str "live stream failed: "
                                    (or (ex-message err) err)))
                     (done)))))))

(deftest ^:integration stream-all-live-haiku
  (async done
    (let [ctx (sdk/context {:model "haiku"})]
      (-> (stream/stream-all ctx "Reply with exactly 'pong'.")
          (p/then (fn [messages]
                    (is (pos? (count messages)))
                    (is (some #(= :result (:type %)) messages))
                    (done)))
          (p/catch (fn [err]
                     (is false (str "live stream-all failed: "
                                    (or (ex-message err) err)))
                     (done)))))))
