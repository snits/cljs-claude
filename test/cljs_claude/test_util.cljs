(ns cljs-claude.test-util)

(defn fake-query
  "Async iterator yielding js-values in order. Tests our iteration logic
   with controlled input — not a mock of the SDK.
   Only implements .next() — sufficient for our manual iteration pattern.
   Does not implement .return(), .throw(), or Symbol.asyncIterator."
  [js-values]
  (let [idx (atom 0)]
    #js {:next (fn []
                 (let [i @idx]
                   (swap! idx inc)
                   (if (< i (count js-values))
                     (js/Promise.resolve #js {:value (nth js-values i) :done false})
                     (js/Promise.resolve #js {:value js/undefined :done true}))))}))
