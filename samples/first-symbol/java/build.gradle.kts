/* Runs the Java examples with shared queries and classpath fixtures. */

plugins { application }

sourceSets.main {
    java.srcDir("../common")
    resources.srcDir("../shared")
}
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:1.1.0")
}
application { mainClass.set("example.Main") }
