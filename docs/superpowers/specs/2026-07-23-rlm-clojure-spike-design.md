# RLM-on-ClojureScript Spike — Design

**Date:** 2026-07-23
**Status:** Approved (Jerry, in-session)
**Reference:** Zhang, Kraska, Khattab — *Recursive Language Models* (arXiv:2512.24601), reference implementation at github.com/alexzhang13/rlm

## Kill question

Can Claude, prompted as an RLM root over an SCI environment, reliably emit
evaluable Clojure and recover from eval errors well enough that a CLJS RLM
scaffold is worth building?

The paper shows RLM quality tracks the root model's code reliability directly
(Qwen3-Coder's syntax errors propagate and make recursion depth >1 *worse*).
Models are better at Python than Clojure; this spike measures whether the gap
matters before we commit to building a real scaffold as a downstream consumer
project.

## Background (one paragraph)

An RLM binds the long prompt as a **variable in a REPL** the model never sees
directly. The root model gets only metadata (length, short prefix) and writes
code to peek, chunk, and transform the prompt — including calling sub-LMs
programmatically inside loops. The answer returns via a REPL variable, so both
input and output are unbounded. The paper's environment is a blocking Python
REPL; ours is SCI (the interpreter under nbb), which cannot block — the async
protocol below is therefore itself under test.

## Scope

Spike. Throwaway-ish code, durable findings. Lives in `spike/rlm/` on branch
`spike/rlm-clojure`, wired via a `:spike` deps.edn alias (adds
`org.babashka/sci`) and a shadow-cljs `:node-script` build. Library `src/` is
not touched.

## Components

Four small namespaces under `spike/rlm/`:

1. **taskgen** — pure, seeded generator: ~300 synthetic diary/log entries
   (~100k chars total) plus computed ground truth for the query *"which
   character appears in the most entries, and how many?"* (OOLONG-lite:
   answering requires touching nearly every entry — forces chunk → sub-LM map
   → reduce).
2. **env** — builds the SCI context:
   - `prompt` bound as a var (the task document)
   - `(llm text)` → promesa promise via `cljs-claude.client/chat` on a haiku
     context
   - `(store! k v)` / `(fetch k)` → keyword-keyed store persisting values
     across turns, usable from inside promise chains (plain `def` works
     for synchronous values; async results need `store!`)
   - `(final! answer)` → terminates the loop
   - stdout captured via SCI print bindings, truncated to ~2k chars
3. **driver** — the RLM loop. System prompt is a Clojure-flavored port of the
   paper's Appendix C prompt including **one in-context decomposition example**
   (the paper's Figure 4a shows this strongly affects first-decomposition
   quality). The root model sees only prompt metadata (length, first 200
   chars). Iterate: chat on a sonnet context → extract ```clojure code block →
   `sci/eval-string` → if the block's value is a thenable, await it → feed
   truncated stdout/error back → repeat until `final!` or 12 iterations.
4. **report** — per-iteration EDN log (code, eval outcome, stdout) written to
   `.scratchpad/`, plus mechanical scoring of the final answer against ground
   truth.

## The async seam

SCI cannot block, so the REPL protocol differs from the paper's Python:

- Each code block's **last expression is awaited by the driver** if it is a
  promise.
- The model persists intermediate results with `store!` inside
  `p/then`/`p/let` chains and reads them back with `fetch` on later
  turns.

This is honestly different from the reference implementation and is part of
what the spike tests: can Claude drive a promise-based REPL protocol
correctly, not just write syntactically valid Clojure.

## Models

- Root: **sonnet** (good coder, cheap enough for repeated trials)
- Sub-calls: **haiku**
- Mirrors the paper's GPT-5 root / GPT-5-mini sub split.
- **Step zero:** one cheap live haiku call through the SDK to confirm auth
  works on this machine before building anything.

## Success criteria (5 trials)

| Criterion | Bar |
|---|---|
| Loop completes (`final!` within 12 iterations) | ≥ 4/5 trials |
| Emitted code blocks eval clean | ≥ 80% across all trials |
| Eval-error recovery | Every error recovered — loop continues productively, no death spirals |
| Answer correctness vs ground truth | ≥ 3/5 trials |

Pass → proceed to brainstorming the real consumer-project scaffold.
Fail → write up the failure modes; consider prompt iteration or Python-envy
mitigations before abandoning.

## Error handling

- Eval exceptions caught; message truncated and fed back as REPL output.
- Sub-LM failures surface as rejected promises → error text fed back.
- Hard cap at 12 iterations per trial.

## Testing

- **TDD the pure parts:** taskgen + scoring, code-block extraction, stdout
  truncation.
- The live loop is manual/integration — no mocked-LLM "tests" (per global
  testing rules: never test mocked behavior).

## Deliverables

- Verdict + per-trial transcripts in `.scratchpad/`
- Findings recorded on the spike's bd issue, closed with the verdict
- The spike code itself stays on the branch; merge/discard decided after the
  verdict

## Out of scope

- Recursion depth > 1 (sub-calls are plain LM calls, not sub-RLMs)
- Cost/latency benchmarking
- Any changes to the cljs-claude public API
- The real consumer-project scaffold (separate project, separate kickoff)
