# RLM-on-ClojureScript Spike Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the smallest real RLM loop (per arXiv:2512.24601) on an SCI environment and measure whether Claude reliably emits evaluable Clojure decompositions.

**Architecture:** Four small namespaces under `spike/rlm/` — a seeded task generator, an SCI environment with injected `llm`/`store!`/`fetch`/`final!`, a driver loop that re-renders the full transcript as a one-shot prompt each iteration (cljs-claude `chat` is single-turn), and an EDN reporter. Root model = sonnet, sub-calls = haiku, both via `cljs-claude.sdk/context`.

**Tech Stack:** ClojureScript (shadow-cljs `:node-script`), SCI 0.15.56, sci.configs (promesa config), promesa, cljs-claude (this repo, source path).

**Spec:** `docs/superpowers/specs/2026-07-23-rlm-clojure-spike-design.md`
**Tracking:** bd issue `cljs-claude-29l`

## Global Constraints

- Branch: `spike/rlm-clojure` (already created; never commit to main)
- All commits: `git commit -s`, message ends with `Assisted-by: Claude:claude-fable-5`
- Do NOT modify anything under `src/` — library code is out of scope
- Task tracking via bd (issue cljs-claude-29l), NOT TodoWrite
- Tests run with: `npx shadow-cljs compile test` (the `:test` build autoruns; exit code + summary line `N failures, M errors` is the signal)
- Live-API steps are marked LIVE; they cost real tokens and must run from this machine's Claude Code CLI auth
- The `.scratchpad/` directory is gitignored — trial transcripts land there and are NOT committed

---

### Task 1: Spike scaffolding + live auth smoke check

**Files:**
- Modify: `deps.edn` (add `:spike` alias)
- Modify: `shadow-cljs.edn` (add alias + `:rlm-spike` build)
- Create: `spike/rlm/main.cljs`

**Interfaces:**
- Produces: `:spike` classpath (source dir `spike/`, deps `org.babashka/sci`, `io.github.babashka/sci.configs`); build `:rlm-spike` → `out/rlm-spike.js`; `rlm.main/-main` CLI with `smoke` subcommand.

- [ ] **Step 1: Add the `:spike` alias to `deps.edn`**

In `deps.edn`, add to the `:aliases` map (after `:test`):

```clojure
  :spike {:extra-paths ["spike"]
          :extra-deps {org.babashka/sci {:mvn/version "0.15.56"}
                       io.github.babashka/sci.configs
                       {:git/url "https://github.com/babashka/sci.configs"
                        :git/sha "a785be2090991bf99ddc1c8cb4923a7217f6e098"}}}
```

- [ ] **Step 2: Wire the alias and build into `shadow-cljs.edn`**

Change `:deps {:aliases [:dev :test]}` to `:deps {:aliases [:dev :test :spike]}` and add to `:builds`:

```clojure
  :rlm-spike {:target    :node-script
              :main      rlm.main/-main
              :output-to "out/rlm-spike.js"}
```

- [ ] **Step 3: Create minimal `spike/rlm/main.cljs` with the smoke subcommand**

```clojure
(ns rlm.main
  "CLI entry for the RLM spike: smoke | trial <seed> | trials."
  (:require [promesa.core :as p]
            [cljs-claude.client :as client]
            [cljs-claude.sdk :as sdk]))

(defn chat-text
  "One-shot chat returning just the response text."
  [ctx prompt]
  (-> (client/chat ctx prompt)
      (p/then :result)))

(defn- smoke []
  (-> (chat-text (sdk/context {:model "haiku"}) "Reply with exactly: ok")
      (p/then (fn [text] (println "smoke ok:" text)))
      (p/catch (fn [err]
                 (println "smoke FAILED:" (ex-message err))
                 (js/process.exit 1)))))

(defn -main [& args]
  (case (first args)
    "smoke" (smoke)
    (println "usage: node out/rlm-spike.js smoke|trial <seed>|trials")))
```

- [ ] **Step 4: Compile the spike build**

Run: `npx shadow-cljs compile rlm-spike`
Expected: `Build completed` with no warnings about missing namespaces.

- [ ] **Step 5 (LIVE): Run the smoke check**

Run: `node out/rlm-spike.js smoke`
Expected: `smoke ok: ok` (auth works via CLI credentials). If it fails with an auth error, STOP — the spike cannot run on this machine; record that on cljs-claude-29l and ask Jerry.

- [ ] **Step 6: Verify the library test suite still passes with the new alias on the classpath**

Run: `npx shadow-cljs compile test`
Expected: `0 failures, 0 errors`.

- [ ] **Step 7: Commit**

```bash
git add deps.edn shadow-cljs.edn spike/rlm/main.cljs
git commit -s -m "spike: scaffolding + auth smoke check for RLM spike

Assisted-by: Claude:claude-fable-5"
```

---

### Task 2: Task generator (TDD)

**Files:**
- Create: `spike/rlm/taskgen.cljs`
- Test: `spike/rlm/taskgen_test.cljs`

**Interfaces:**
- Produces:
  - `rlm.taskgen/query` — string, the question posed to the RLM
  - `rlm.taskgen/characters` — vector of 8 name strings
  - `(rlm.taskgen/generate {:n-entries int :seed int})` → `{:document string :counts {name int} :truth {:character string :count int}}` (defaults n-entries 300, seed 42; document is newline-joined entries; truth is the unique argmax)
  - `(rlm.taskgen/correct? truth answer-string)` → boolean

- [ ] **Step 1: Write the failing tests**

Create `spike/rlm/taskgen_test.cljs`:

```clojure
(ns rlm.taskgen-test
  (:require [cljs.test :refer-macros [deftest is]]
            [clojure.string :as str]
            [rlm.taskgen :as taskgen]))

(deftest deterministic-for-same-seed
  (is (= (taskgen/generate {:seed 42})
         (taskgen/generate {:seed 42})))
  (is (not= (:document (taskgen/generate {:seed 42}))
            (:document (taskgen/generate {:seed 43})))))

(deftest counts-match-independent-recount
  (let [{:keys [document counts]} (taskgen/generate {})
        lines (str/split-lines document)]
    (doseq [c taskgen/characters]
      (is (= (get counts c)
             (count (filter #(str/includes? % c) lines)))
          (str "count mismatch for " c)))))

(deftest truth-is-unique-argmax
  (let [{:keys [counts truth]} (taskgen/generate {})]
    (is (= (:count truth) (apply max (vals counts))))
    (is (= 1 (count (filter #(= (:count truth) %) (vals counts)))))))

(deftest document-size-in-range
  (let [n (count (:document (taskgen/generate {})))]
    (is (<= 60000 n 140000) (str "document was " n " chars"))))

(deftest correct?-accepts-and-rejects
  (let [truth {:character "Greta" :count 41}]
    (is (taskgen/correct? truth "Greta appears most, in 41 entries."))
    (is (taskgen/correct? truth "The answer is greta with 41 mentions"))
    (is (not (taskgen/correct? truth "Greta appears in 141 entries.")))
    (is (not (taskgen/correct? truth "Bob appears in 41 entries.")))
    (is (not (taskgen/correct? truth nil)))))
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `npx shadow-cljs compile test`
Expected: FAIL — compile error, namespace `rlm.taskgen` not found.

- [ ] **Step 3: Implement `spike/rlm/taskgen.cljs`**

```clojure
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
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `npx shadow-cljs compile test`
Expected: PASS — `0 failures, 0 errors` (spike tests + existing library tests).

- [ ] **Step 5: Commit**

```bash
git add spike/rlm/taskgen.cljs spike/rlm/taskgen_test.cljs
git commit -s -m "spike: seeded synthetic aggregation task generator

Assisted-by: Claude:claude-fable-5"
```

---

### Task 3: Code-block extraction + truncation (TDD)

**Files:**
- Create: `spike/rlm/util.cljs`
- Test: `spike/rlm/util_test.cljs`

**Interfaces:**
- Produces:
  - `(rlm.util/extract-code-block text)` → string (contents of the LAST ` ```clojure ` fenced block) or nil
  - `(rlm.util/truncate s max-chars)` → s unchanged, or first max-chars + `"\n... [truncated N chars]"`

- [ ] **Step 1: Write the failing tests**

Create `spike/rlm/util_test.cljs`:

```clojure
(ns rlm.util-test
  (:require [cljs.test :refer-macros [deftest is]]
            [clojure.string :as str]
            [rlm.util :as util]))

(deftest extracts-single-block
  (is (= "(+ 1 2)\n"
         (util/extract-code-block
          "Here is my plan.\n```clojure\n(+ 1 2)\n```\nDone."))))

(deftest extracts-last-of-multiple-blocks
  (is (= "(second)\n"
         (util/extract-code-block
          "```clojure\n(first)\n```\ntext\n```clojure\n(second)\n```"))))

(deftest multiline-block-preserved
  (is (= "(def x 1)\n(println\n  x)\n"
         (util/extract-code-block
          "```clojure\n(def x 1)\n(println\n  x)\n```"))))

(deftest nil-when-no-clojure-block
  (is (nil? (util/extract-code-block "no code here")))
  (is (nil? (util/extract-code-block "```python\nprint(1)\n```"))))

(deftest truncate-short-string-unchanged
  (is (= "abc" (util/truncate "abc" 10))))

(deftest truncate-long-string-marked
  (let [t (util/truncate (apply str (repeat 100 "x")) 10)]
    (is (str/starts-with? t "xxxxxxxxxx\n... [truncated 90 chars]"))))
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `npx shadow-cljs compile test`
Expected: FAIL — compile error, namespace `rlm.util` not found.

- [ ] **Step 3: Implement `spike/rlm/util.cljs`**

Note: use `[\s\S]` instead of `(?s)` — JS regexes do not support inline dotall.

```clojure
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
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `npx shadow-cljs compile test`
Expected: PASS — `0 failures, 0 errors`.

- [ ] **Step 5: Commit**

```bash
git add spike/rlm/util.cljs spike/rlm/util_test.cljs
git commit -s -m "spike: code-block extraction and output truncation

Assisted-by: Claude:claude-fable-5"
```

---

### Task 4: SCI environment (TDD)

**Files:**
- Create: `spike/rlm/env.cljs`
- Test: `spike/rlm/env_test.cljs`

**Interfaces:**
- Consumes: nothing from other spike namespaces
- Produces:
  - `(rlm.env/make-env {:document string :llm-fn (fn [text] promise-of-string)})` → env map `{:ctx :state :stdout}`
  - `(rlm.env/eval-code env code-string)` → promise of `{:value any :stdout string :error string-or-nil}`; a thenable last-expression value is awaited before resolving
  - `(rlm.env/final env)` → the answer string set by `(final! ...)` inside the env, or nil
  - Inside SCI, user code sees: `prompt`, `(llm text)`, `(store! k v)`, `(fetch k)`, `(final! s)`, and can `(require '[promesa.core :as p])` and `(require '[clojure.string :as str])`

- [ ] **Step 1: Write the failing tests**

Create `spike/rlm/env_test.cljs`:

```clojure
(ns rlm.env-test
  (:require [cljs.test :refer-macros [deftest is async]]
            [promesa.core :as p]
            [rlm.env :as env]))

(defn- fake-llm [reply]
  (fn [_text] (p/resolved reply)))

(deftest prompt-is-visible-and-stdout-captured
  (async done
    (let [e (env/make-env {:document "hello world" :llm-fn (fake-llm "x")})]
      (-> (env/eval-code e "(println (count prompt))")
          (p/then (fn [{:keys [stdout error]}]
                    (is (nil? error))
                    (is (= "11\n" stdout))
                    (done)))))))

(deftest plain-value-returned
  (async done
    (let [e (env/make-env {:document "d" :llm-fn (fake-llm "x")})]
      (-> (env/eval-code e "(+ 1 2)")
          (p/then (fn [{:keys [value error]}]
                    (is (nil? error))
                    (is (= 3 value))
                    (done)))))))

(deftest defs-persist-across-evals
  (async done
    (let [e (env/make-env {:document "d" :llm-fn (fake-llm "x")})]
      (-> (env/eval-code e "(def forty 40)")
          (p/then (fn [_] (env/eval-code e "(+ forty 2)")))
          (p/then (fn [{:keys [value]}]
                    (is (= 42 value))
                    (done)))))))

(deftest promise-last-expression-awaited-and-store-works
  (async done
    (let [e (env/make-env {:document "d" :llm-fn (fake-llm "sub-answer")})]
      (-> (env/eval-code e
            "(require '[promesa.core :as p])\n(p/then (llm \"q\") (fn [r] (store! :r r)))")
          (p/then (fn [{:keys [error]}]
                    (is (nil? error))
                    (env/eval-code e "(fetch :r)")))
          (p/then (fn [{:keys [value]}]
                    (is (= "sub-answer" value))
                    (done)))))))

(deftest eval-error-reported-not-thrown
  (async done
    (let [e (env/make-env {:document "d" :llm-fn (fake-llm "x")})]
      (-> (env/eval-code e "(this-does-not-exist)")
          (p/then (fn [{:keys [error]}]
                    (is (string? error))
                    (is (re-find #"(?i)could not resolve" error))
                    (done)))))))

(deftest rejected-llm-promise-becomes-error
  (async done
    (let [e (env/make-env {:document "d"
                           :llm-fn (fn [_] (p/rejected (ex-info "boom" {})))})]
      (-> (env/eval-code e "(llm \"q\")")
          (p/then (fn [{:keys [error]}]
                    (is (string? error))
                    (is (re-find #"boom" error))
                    (done)))))))

(deftest final!-sets-final
  (async done
    (let [e (env/make-env {:document "d" :llm-fn (fake-llm "x")})]
      (is (nil? (env/final e)))
      (-> (env/eval-code e "(final! \"the answer\")")
          (p/then (fn [_]
                    (is (= "the answer" (env/final e)))
                    (done)))))))
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `npx shadow-cljs compile test`
Expected: FAIL — compile error, namespace `rlm.env` not found.

- [ ] **Step 3: Implement `spike/rlm/env.cljs`**

```clojure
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
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `npx shadow-cljs compile test`
Expected: PASS — `0 failures, 0 errors`. If the promesa config namespace fails to load, check the sci.configs git dep resolved (`clojure -A:spike -Spath | tr ':' '\n' | grep sci`).

- [ ] **Step 5: Commit**

```bash
git add spike/rlm/env.cljs spike/rlm/env_test.cljs
git commit -s -m "spike: SCI environment with llm/store!/fetch/final! injection

Assisted-by: Claude:claude-fable-5"
```

---

### Task 5: System prompt + driver loop (TDD)

**Files:**
- Create: `spike/rlm/prompt.cljs`
- Create: `spike/rlm/driver.cljs`
- Test: `spike/rlm/prompt_test.cljs`
- Test: `spike/rlm/driver_test.cljs`

**Interfaces:**
- Consumes: `rlm.env/make-env`, `rlm.env/eval-code`, `rlm.env/final`, `rlm.util/extract-code-block`, `rlm.util/truncate`
- Produces:
  - `(rlm.prompt/render {:document string :query string :history vector})` → string (the full one-shot prompt). History entries are maps with keys `:code :value :stdout :error` (or `:code nil :response :error` for no-block turns).
  - `(rlm.driver/run-trial {:document :query :root-chat-fn :llm-fn})` → promise of `{:answer string-or-nil :iterations vector :completed? bool}`. `root-chat-fn`: string → promise of the root model's reply text. Hard cap `rlm.driver/max-iters` = 12.

- [ ] **Step 1: Write the failing prompt tests**

Create `spike/rlm/prompt_test.cljs`:

```clojure
(ns rlm.prompt-test
  (:require [cljs.test :refer-macros [deftest is]]
            [clojure.string :as str]
            [rlm.prompt :as prompt]))

(deftest first-turn-has-metadata-no-history
  (let [r (prompt/render {:document "abcdef" :query "How many x?" :history []})]
    (is (str/includes? r "How many x?"))
    (is (str/includes? r "6 chars"))
    (is (str/includes? r "abcdef"))
    (is (str/includes? r "first turn"))))

(deftest history-turns-rendered-with-error-and-stdout
  (let [r (prompt/render
           {:document "abcdef" :query "q"
            :history [{:code "(+ 1 2)" :value "3" :stdout "hi\n" :error nil}
                      {:code "(boom" :value nil :stdout ""
                       :error "EOF while reading"}]})]
    (is (str/includes? r "(+ 1 2)"))
    (is (str/includes? r "value: 3"))
    (is (str/includes? r "hi\n"))
    (is (str/includes? r "ERROR: EOF while reading"))))

(deftest no-code-turn-rendered
  (let [r (prompt/render
           {:document "abcdef" :query "q"
            :history [{:code nil :response "I will think about it."
                       :error "no ```clojure block found in reply"}]})]
    (is (str/includes? r "no ```clojure block"))))
```

- [ ] **Step 2: Write the failing driver tests**

Create `spike/rlm/driver_test.cljs`:

```clojure
(ns rlm.driver-test
  (:require [cljs.test :refer-macros [deftest is async]]
            [promesa.core :as p]
            [rlm.driver :as driver]))

(defn- scripted
  "Root chat fake: returns canned replies in order, repeating the last."
  [replies]
  (let [i (atom -1)]
    (fn [_prompt]
      (p/resolved (nth replies (swap! i inc) (last replies))))))

(def ^:private fake-llm (fn [_] (p/resolved "irrelevant")))

(deftest happy-path-two-turns
  (async done
    (-> (driver/run-trial
         {:document "doc" :query "q" :llm-fn fake-llm
          :root-chat-fn
          (scripted ["peek:\n```clojure\n(println (count prompt))\n```"
                     "```clojure\n(final! \"Bob: 41\")\n```"])})
        (p/then (fn [{:keys [answer completed? iterations]}]
                  (is completed?)
                  (is (= "Bob: 41" answer))
                  (is (= 2 (count iterations)))
                  (is (= "3\n" (:stdout (first iterations))))
                  (done))))))

(deftest eval-error-fed-back-and-recovered
  (async done
    (-> (driver/run-trial
         {:document "doc" :query "q" :llm-fn fake-llm
          :root-chat-fn
          (scripted ["```clojure\n(this-does-not-exist)\n```"
                     "```clojure\n(final! \"recovered\")\n```"])})
        (p/then (fn [{:keys [answer completed? iterations]}]
                  (is completed?)
                  (is (= "recovered" answer))
                  (is (string? (:error (first iterations))))
                  (done))))))

(deftest reply-without-code-block-nudged
  (async done
    (-> (driver/run-trial
         {:document "doc" :query "q" :llm-fn fake-llm
          :root-chat-fn
          (scripted ["Let me think about this first."
                     "```clojure\n(final! \"ok\")\n```"])})
        (p/then (fn [{:keys [completed? iterations]}]
                  (is completed?)
                  (is (nil? (:code (first iterations))))
                  (is (re-find #"no ```clojure block"
                               (:error (first iterations))))
                  (done))))))

(deftest max-iters-cap
  (async done
    (-> (driver/run-trial
         {:document "doc" :query "q" :llm-fn fake-llm
          :root-chat-fn (scripted ["```clojure\n(+ 1 1)\n```"])})
        (p/then (fn [{:keys [answer completed? iterations]}]
                  (is (not completed?))
                  (is (nil? answer))
                  (is (= driver/max-iters (count iterations)))
                  (done))))))
```

- [ ] **Step 3: Run tests to verify they fail**

Run: `npx shadow-cljs compile test`
Expected: FAIL — compile errors, namespaces `rlm.prompt` / `rlm.driver` not found.

- [ ] **Step 4: Implement `spike/rlm/prompt.cljs`**

```clojure
(ns rlm.prompt
  "The RLM root system prompt (Clojure port of the paper's Appendix C
   REPL prompt, with one in-context decomposition example) and the
   transcript renderer. chat is single-turn, so every iteration re-sends
   the full rendered transcript as one prompt.")

(def system-prompt
  "You are the root of a Recursive Language Model (RLM). A long document
is bound to the var `prompt` (a Clojure string) inside a live Clojure
(SCI) REPL. You never see the whole document; you work with it by
writing code.

Each of your replies must contain EXACTLY ONE ```clojure code block.
It is evaluated in the REPL, and you are shown: the value of the last
expression (truncated), everything you println'd (truncated to 2000
chars), and any error message.

Environment:
- prompt        — the document (a string)
- (llm text)    — ask a sub-LM; returns a PROMISE of a string answer.
                  Keep each call's input under ~30000 chars.
- (store! k v)  — persist v under keyword k across turns; works inside
                  promise callbacks. Returns k.
- (fetch k)     — retrieve a stored value.
- (final! s)    — submit the final answer string and stop.
- Libraries: (require '[promesa.core :as p] '[clojure.string :as str])

Rules:
- If the last expression of your block is a promise, the REPL awaits it
  before showing you the result. Values that arrive inside promise
  callbacks must be saved with store! — then read them with fetch on a
  later turn.
- Vars you def persist across turns.
- Strategy: peek at the document's structure first; then chunk it; then
  map sub-LM calls over chunks with (p/all ...); then aggregate in code;
  then (final! ...). Do the aggregation yourself in Clojure when
  possible — only use the sub-LM for language understanding.

Worked example (a different task: find the most common date).
Turn 1:
```clojure
(println \"length:\" (count prompt))
(println (subs prompt 0 400))
```
Turn 2 (the document turned out to be line-oriented):
```clojure
(require '[promesa.core :as p] '[clojure.string :as str])
(def chunks (mapv #(str/join \"\\n\" %)
                  (partition-all 40 (str/split-lines prompt))))
(println \"chunks:\" (count chunks))
(p/then (p/all (mapv (fn [c]
                       (llm (str \"List every date mentioned, one per line, nothing else:\\n\\n\" c)))
                     chunks))
        (fn [rs] (store! :chunk-results rs)))
```
Turn 3:
```clojure
(require '[clojure.string :as str])
(def date-freqs (frequencies (mapcat str/split-lines (fetch :chunk-results))))
(println (take 5 (sort-by val > date-freqs)))
```
Turn 4:
```clojure
(final! \"The most common date is 1887-03-02, appearing 7 times.\")
```")

(defn- render-turn [i {:keys [code value stdout error]}]
  (str "### Turn " (inc i) " code:\n"
       (if code
         (str "```clojure\n" code "\n```\n")
         "(no code block was found in your reply)\n")
       (when error (str "ERROR: " error "\n"))
       (when (seq stdout) (str "stdout:\n" stdout "\n"))
       (when (and code (nil? error)) (str "value: " value "\n"))))

(defn render
  "Builds the full one-shot prompt for the root model."
  [{:keys [document query history]}]
  (str system-prompt
       "\n\n## Task\n"
       "Query: " query "\n"
       "Document length: " (count document) " chars\n"
       "Document preview (first 200 chars):\n"
       (subs document 0 (min 200 (count document))) "\n"
       "\n## REPL history\n"
       (if (empty? history)
         "(none yet — this is your first turn)\n"
         (apply str (map-indexed render-turn history)))
       "\nReply with your next single ```clojure code block."))
```

- [ ] **Step 5: Implement `spike/rlm/driver.cljs`**

```clojure
(ns rlm.driver
  "The RLM loop: render transcript -> root model -> extract code ->
   eval in the SCI env -> feed truncated results back -> until final!
   or the iteration cap."
  (:require [promesa.core :as p]
            [rlm.env :as env]
            [rlm.prompt :as prompt]
            [rlm.util :as util]))

(def max-iters 12)
(def output-limit 2000)

(defn run-trial
  "Runs one RLM trial. root-chat-fn: string -> promise of reply text.
   llm-fn: string -> promise of sub-answer text. Resolves to
   {:answer string-or-nil :iterations [entry ...] :completed? bool}."
  [{:keys [document query root-chat-fn llm-fn]}]
  (let [e (env/make-env {:document document :llm-fn llm-fn})]
    (p/loop [history [] i 1]
      (if (> i max-iters)
        {:answer     (env/final e)
         :iterations history
         :completed? (some? (env/final e))}
        (p/let [reply (root-chat-fn (prompt/render {:document document
                                                    :query    query
                                                    :history  history}))
                code  (util/extract-code-block reply)]
          (if (nil? code)
            (p/recur (conj history
                           {:code     nil
                            :response (util/truncate reply output-limit)
                            :error    "no ```clojure block found in reply"})
                     (inc i))
            (p/let [{:keys [value stdout error]} (env/eval-code e code)]
              (let [history' (conj history
                                   {:code   code
                                    :value  (util/truncate (pr-str value)
                                                           output-limit)
                                    :stdout (util/truncate stdout output-limit)
                                    :error  error})]
                (if (env/final e)
                  {:answer     (env/final e)
                   :iterations history'
                   :completed? true}
                  (p/recur history' (inc i)))))))))))
```

- [ ] **Step 6: Run tests to verify they pass**

Run: `npx shadow-cljs compile test`
Expected: PASS — `0 failures, 0 errors`.

- [ ] **Step 7: Commit**

```bash
git add spike/rlm/prompt.cljs spike/rlm/prompt_test.cljs \
        spike/rlm/driver.cljs spike/rlm/driver_test.cljs
git commit -s -m "spike: RLM system prompt and driver loop

Assisted-by: Claude:claude-fable-5"
```

---

### Task 6: Report + trial wiring (TDD for summarize)

**Files:**
- Create: `spike/rlm/report.cljs`
- Test: `spike/rlm/report_test.cljs`
- Modify: `spike/rlm/main.cljs` (add `trial` and `trials` subcommands)

**Interfaces:**
- Consumes: `rlm.driver/run-trial`, `rlm.taskgen/generate`, `rlm.taskgen/correct?`, `rlm.taskgen/query`, `rlm.main/chat-text`
- Produces:
  - `(rlm.report/summarize trials)` → verdict map (fields below); trials are run-trial results with `:correct?` assoc'd
  - `(rlm.report/write-trial! n data)` / `(rlm.report/write-verdict! data)` → EDN files under `.scratchpad/rlm-spike/`
  - CLI: `node out/rlm-spike.js trial <seed>` and `node out/rlm-spike.js trials`

- [ ] **Step 1: Write the failing summarize test**

Create `spike/rlm/report_test.cljs`:

```clojure
(ns rlm.report-test
  (:require [cljs.test :refer-macros [deftest is]]
            [rlm.report :as report]))

(deftest summarize-computes-verdict-fields
  (let [trials
        [{:completed? true :correct? true
          :iterations [{:code "(a)" :error nil}
                       {:code "(b)" :error "boom"}
                       {:code "(c)" :error nil}]}
         {:completed? true :correct? false
          :iterations [{:code nil :error "no ```clojure block found in reply"}
                       {:code "(d)" :error nil}]}
         {:completed? false :correct? false
          :iterations [{:code "(e)" :error "boom"}]}]
        v (report/summarize trials)]
    (is (= 3 (:n-trials v)))
    (is (= 2 (:completed v)))
    (is (= 1 (:correct v)))
    ;; only iterations that had a code block count toward the clean rate
    (is (= 5 (:code-blocks v)))
    (is (= 3 (:clean-blocks v)))
    (is (= 0.6 (:clean-rate v)))
    (is (= 2 (:trials-with-eval-errors v)))
    (is (= 1 (:trials-with-eval-errors-completed v)))))
```

- [ ] **Step 2: Run test to verify it fails**

Run: `npx shadow-cljs compile test`
Expected: FAIL — compile error, namespace `rlm.report` not found.

- [ ] **Step 3: Implement `spike/rlm/report.cljs`**

```clojure
(ns rlm.report
  "Trial transcripts and the spike verdict, written as EDN under
   .scratchpad/rlm-spike/ (gitignored)."
  (:require ["fs" :as fs]
            [cljs.pprint :as pp]))

(def out-dir ".scratchpad/rlm-spike")

(defn- write-edn! [filename data]
  (fs/mkdirSync out-dir #js {:recursive true})
  (fs/writeFileSync (str out-dir "/" filename)
                    (with-out-str (pp/pprint data))))

(defn write-trial! [n data]
  (write-edn! (str "trial-" n ".edn") data))

(defn write-verdict! [data]
  (write-edn! "verdict.edn" data))

(defn summarize
  "Verdict fields against the spec's success bar. Only iterations that
   produced a code block count toward the clean rate; eval errors are
   iterations with a code block and a non-nil :error."
  [trials]
  (let [iters        (mapcat :iterations trials)
        code-iters   (filter :code iters)
        clean        (filter #(nil? (:error %)) code-iters)
        eval-error?  (fn [t] (some #(and (:code %) (:error %))
                                   (:iterations t)))
        error-trials (filter eval-error? trials)]
    {:n-trials                          (count trials)
     :completed                         (count (filter :completed? trials))
     :correct                           (count (filter :correct? trials))
     :code-blocks                       (count code-iters)
     :clean-blocks                      (count clean)
     :clean-rate                        (if (seq code-iters)
                                          (/ (count clean)
                                             (count code-iters))
                                          1)
     :trials-with-eval-errors           (count error-trials)
     :trials-with-eval-errors-completed (count (filter :completed?
                                                       error-trials))}))
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `npx shadow-cljs compile test`
Expected: PASS — `0 failures, 0 errors`.

- [ ] **Step 5: Wire `trial` and `trials` subcommands into `spike/rlm/main.cljs`**

Replace the file contents with:

```clojure
(ns rlm.main
  "CLI entry for the RLM spike: smoke | trial <seed> | trials."
  (:require [promesa.core :as p]
            [cljs-claude.client :as client]
            [cljs-claude.sdk :as sdk]
            [rlm.driver :as driver]
            [rlm.report :as report]
            [rlm.taskgen :as taskgen]))

(defn chat-text
  "One-shot chat returning just the response text."
  [ctx prompt]
  (-> (client/chat ctx prompt)
      (p/then :result)))

(defn- smoke []
  (-> (chat-text (sdk/context {:model "haiku"}) "Reply with exactly: ok")
      (p/then (fn [text] (println "smoke ok:" text)))
      (p/catch (fn [err]
                 (println "smoke FAILED:" (ex-message err))
                 (js/process.exit 1)))))

(defn- run-live-trial [n seed]
  (let [root-ctx (sdk/context {:model "sonnet"})
        sub-ctx  (sdk/context {:model "haiku"})
        {:keys [document truth]} (taskgen/generate {:seed seed})]
    (println "trial" n "starting, seed" seed
             "truth" (pr-str truth))
    (-> (driver/run-trial {:document     document
                           :query        taskgen/query
                           :root-chat-fn (fn [text] (chat-text root-ctx text))
                           :llm-fn       (fn [text] (chat-text sub-ctx text))})
        (p/then (fn [{:keys [answer] :as result}]
                  (let [r (assoc result
                                 :seed seed
                                 :truth truth
                                 :correct? (taskgen/correct? truth answer))]
                    (report/write-trial! n r)
                    (println "trial" n
                             "completed?" (:completed? r)
                             "correct?" (:correct? r)
                             "iters" (count (:iterations r))
                             "answer:" (pr-str answer))
                    r))))))

(defn- run-trials []
  (-> (p/loop [n 1 acc []]
        (if (> n 5)
          acc
          (p/let [r (run-live-trial n (+ 41 n))]
            (p/recur (inc n) (conj acc r)))))
      (p/then (fn [trials]
                (let [verdict (report/summarize trials)]
                  (report/write-verdict! verdict)
                  (println "VERDICT:" (pr-str verdict)))))
      (p/catch (fn [err]
                 (println "trials FAILED:" (ex-message err))
                 (js/process.exit 1)))))

(defn -main [& args]
  (case (first args)
    "smoke"  (smoke)
    "trial"  (-> (run-live-trial 0 (js/parseInt (or (second args) "42")))
                 (p/catch (fn [err]
                            (println "trial FAILED:" (ex-message err))
                            (js/process.exit 1))))
    "trials" (run-trials)
    (println "usage: node out/rlm-spike.js smoke|trial <seed>|trials")))
```

- [ ] **Step 6: Compile the spike build**

Run: `npx shadow-cljs compile rlm-spike`
Expected: `Build completed`, no warnings.

- [ ] **Step 7: Commit**

```bash
git add spike/rlm/report.cljs spike/rlm/report_test.cljs spike/rlm/main.cljs
git commit -s -m "spike: trial reporting and live-run CLI wiring

Assisted-by: Claude:claude-fable-5"
```

---

### Task 7 (LIVE): Run the trials and record the verdict

**Files:**
- Create (runtime output, not committed): `.scratchpad/rlm-spike/trial-*.edn`, `verdict.edn`

**Interfaces:**
- Consumes: everything above; bd issue `cljs-claude-29l`

Success bar (from the spec): ≥4/5 completed within 12 iterations; clean-rate ≥ 0.80; every trial with eval errors still completed (no death spirals); ≥3/5 correct.

- [ ] **Step 1: Single live trial as a shakedown**

Run: `node out/rlm-spike.js trial 42` (run in background; expect minutes — the root re-reads a growing transcript and sub-calls fan out).
Expected: `trial 0 completed? true ...` and `.scratchpad/rlm-spike/trial-0.edn` written.

- [ ] **Step 2: Inspect the shakedown transcript**

Read `.scratchpad/rlm-spike/trial-0.edn`. Check qualitatively: did the model peek before chunking? Are eval errors (if any) followed by a corrected block? If the trial died on a protocol misunderstanding (e.g. it never used `store!`), fix the system prompt in `rlm.prompt`, re-run tests + this step, and commit the prompt change before proceeding.

- [ ] **Step 3: Full run of 5 trials**

Run: `node out/rlm-spike.js trials` (background; up to ~30 min).
Expected: five `trial N completed? ...` lines and a final `VERDICT: {...}` line; `verdict.edn` written.

- [ ] **Step 4: Score against the bar and record the verdict**

Compare `verdict.edn` to the success bar. Then:

```bash
bd update cljs-claude-29l --notes="Verdict: <pass|fail>. completed=<n>/5, clean-rate=<r>, correct=<n>/5, error-trials-completed=<a>/<b>. Transcripts in .scratchpad/rlm-spike/."
bd close cljs-claude-29l --reason="Spike complete: <one-line verdict>"
```

Also note any cljs-claude API gaps discovered (e.g. multi-turn conversation support — `chat` only reads the first message) as new bd issues.

- [ ] **Step 5: Final commit + session close**

```bash
git status   # only intended files
git add -u && git commit -s -m "spike: final adjustments from live runs

Assisted-by: Claude:claude-fable-5"
```

Report the verdict to Jerry with the transcript paths. Merge/discard decision on the branch is Jerry's, per the spec.
