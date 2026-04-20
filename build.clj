(ns build
  (:require [clojure.tools.build.api :as b]
            [deps-deploy.deps-deploy :as deploy]))

(def lib 'io.github.snits/cljs-claude)
(def version "0.1.0")
(def class-dir "target/classes")
(def jar-file (format "target/%s-%s.jar" (name lib) version))
(def basis (delay (b/create-basis {:project "deps.edn"})))

(def scm {:url "https://github.com/snits/cljs-claude"
           :connection "scm:git:git://github.com/snits/cljs-claude.git"
           :developerConnection "scm:git:ssh://git@github.com/snits/cljs-claude.git"
           :tag (str "v" version)})

(def pom-data
  [[:description "ClojureScript bindings for the Claude Agent SDK."]
   [:url "https://github.com/snits/cljs-claude"]
   [:licenses
    [:license
     [:name "EPL-2.0"]
     [:url "https://opensource.org/license/EPL-2.0"]]]
   [:scm
    [:url (:url scm)]
    [:connection (:connection scm)]
    [:developerConnection (:developerConnection scm)]
    [:tag (:tag scm)]]
   [:properties
    [:project.build.sourceEncoding "UTF-8"]]])

(defn clean [_]
  (b/delete {:path "target"}))

(defn jar [_]
  (clean nil)
  (b/write-pom {:class-dir class-dir
                :lib lib
                :version version
                :basis @basis
                :src-dirs ["src"]
                :pom-data pom-data})
  (b/copy-dir {:src-dirs ["src"]
               :target-dir class-dir})
  (b/jar {:class-dir class-dir
           :jar-file jar-file})
  (println (str "Built " jar-file)))

(defn install [_]
  (jar nil)
  (b/install {:basis @basis
              :lib lib
              :version version
              :jar-file jar-file
              :class-dir class-dir})
  (println (str "Installed " lib " " version " to local Maven repo")))

(defn deploy [_]
  (jar nil)
  (deploy/deploy {:installer :remote
                  :artifact (b/resolve-path jar-file)
                  :pom-file (b/pom-path {:lib lib :class-dir class-dir})}))
