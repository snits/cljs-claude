(ns rlm.util
  "Text plumbing for the RLM loop: fenced-block extraction and
   truncation of REPL output before it re-enters the root context.")

(defn extract-code-block
  "Contents of the last ```clojure fenced block in text, or nil."
  [text]
  (->> (re-seq #"```clojure[ \t]*\n([\s\S]*?)```" text)
       (map second)
       last))

(defn truncate
  "Caps s at max-chars, appending a marker with the elided length."
  [s max-chars]
  (let [s (str s)]
    (if (<= (count s) max-chars)
      s
      (str (subs s 0 max-chars)
           "\n... [truncated " (- (count s) max-chars) " chars]"))))
