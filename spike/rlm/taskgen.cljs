(ns rlm.taskgen
  "Synthetic aggregation task: N log entries where the answer requires
   touching nearly every entry (OOLONG-lite). Ground truth is computed
   during generation, so scoring is mechanical."
  (:require [clojure.string :as str]))

(def query
  "Which character appears in the most entries, and in how many entries?")

(def characters
  ["Alice" "Bob" "Clara" "Dmitri" "Esme" "Farid" "Greta" "Henrik"])

(def ^:private fillers
  ["The morning shift dragged on with inventory checks and the usual paperwork backlog piling up near the stockroom door."
   "Weather turned foul by mid-afternoon and the road past the mill flooded again where the culvert never got repaired."
   "Spent an hour reconciling the ledger against the delivery manifests; two crates remain unaccounted for."
   "The generator coughed twice before settling into its usual hum, which nobody trusts anymore."
   "Market prices for salt and rope crept up again; the co-op is muttering about renegotiating contracts."
   "A stray dog adopted the loading dock and refuses all attempts at eviction, gaining allies daily."
   "The night watch reported nothing unusual except the lighthouse blinking out of rhythm for a spell."
   "Repairs on the east fence are half done and the lumber order is late for the third week running."])

(def ^:private mention-templates
  ["%s stopped by to argue about the ledger totals before storming off."
   "Saw %s down at the docks haggling over crate fees again."
   "%s left a note asking about the missing manifest pages."
   "Had a long talk with %s about the fence repairs and the lumber order."
   "%s covered the late shift without being asked, which was noted."])

;; Park-Miller LCG. Multiplier chosen so products stay under 2^53
;; (JS float precision).
(def ^:private modulus 2147483647)

(defn- next-seed [seed]
  (mod (* 48271 seed) modulus))

(defn- pick
  "Deterministic pick from coll. Returns [next-seed item]."
  [seed coll]
  (let [s (next-seed seed)]
    [s (nth coll (mod s (count coll)))]))

(defn- mention [template character]
  (str/replace template "%s" character))

(defn- gen-entry
  "Returns [next-seed line mentioned-characters-set]."
  [seed idx]
  (let [[s1 f1]  (pick seed fillers)
        [s2 f2]  (pick s1 fillers)
        s3       (next-seed s2)
        n-m      (mod s3 3)]
    (case n-m
      0 [s3 (str "Entry " (inc idx) ": " f1 " " f2) #{}]
      1 (let [[sa c] (pick s3 characters)
              [sb t] (pick sa mention-templates)]
          [sb (str "Entry " (inc idx) ": " f1 " " (mention t c) " " f2) #{c}])
      2 (let [[sa c1]  (pick s3 characters)
              [sb t1]  (pick sa mention-templates)
              sc       (next-seed sb)
              c2-idx   (mod (+ (.indexOf characters c1) 1 (mod sc 7))
                            (count characters))
              c2       (nth characters c2-idx)
              [sd t2]  (pick sc mention-templates)]
          [sd
           (str "Entry " (inc idx) ": " f1 " " (mention t1 c1) " "
                (mention t2 c2) " " f2)
           #{c1 c2}]))))

(defn generate
  "Generates the task. If the max mention count is tied, retries with
   (inc seed) so :truth is always a unique argmax."
  [{:keys [n-entries seed] :or {n-entries 300 seed 42} :as opts}]
  (loop [s (if (zero? seed) 1 seed)
         i 0
         lines []
         counts (zipmap characters (repeat 0))]
    (if (= i n-entries)
      (let [max-count (apply max (vals counts))
            winners   (filterv #(= max-count (get counts %)) characters)]
        (if (= 1 (count winners))
          {:document (str/join "\n" lines)
           :counts   counts
           :truth    {:character (first winners) :count max-count}}
          (generate (assoc opts :seed (inc seed)))))
      (let [[s' line mentioned] (gen-entry s i)]
        (recur s' (inc i) (conj lines line)
               (reduce (fn [c ch] (update c ch inc)) counts mentioned))))))

(defn correct?
  "True when the answer names the right character (case-insensitive) and
   contains the exact count as a standalone number."
  [{:keys [character] :as truth} answer]
  (boolean
   (and (string? answer)
        (str/includes? (str/lower-case answer) (str/lower-case character))
        (re-find (re-pattern (str "\\b" (:count truth) "\\b")) answer))))
