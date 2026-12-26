plugins { application }

sourceSets.main {
    java.srcDir("../common")
    resources.srcDir("../shared")
}
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:0.1.0-SNAPSHOT")
}
application { mainClass.set("example.Main") }
