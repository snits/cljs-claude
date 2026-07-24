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
