plugins { alias(libs.plugins.kotlin.jvm); alias(libs.plugins.kotlin.serialization); `java-library` }
kotlin { jvmToolchain(17) }
dependencies {
    api(libs.serialization.json)
    api(libs.okhttp)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.json.schema.validator)
}
// Contract fixtures come straight from fc-contracts so tests and the spec can't drift.
sourceSets["test"].resources.srcDir(rootDir.resolve("../fc-contracts"))
tasks.test { reports.junitXml.required.set(true) }
