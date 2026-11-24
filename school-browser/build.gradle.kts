plugins { id("com.android.library") }
android {
    namespace = "com.lzx21.schoolbrowser"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig {
        minSdk = 26
        buildConfigField("boolean", "DIAGNOSTICS", providers.gradleProperty("qingkeEmulator").map { it.toBoolean().toString() }.orElse("false").get())
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    // Keep the browser engine behind Java interfaces; the app does not depend on Gecko types.
    implementation("org.mozilla.geckoview:geckoview:160.0.20261104181552") {
        // The engine only observes ProcessLifecycleOwner's stable public API.
        // Keep the app's lifecycle family aligned, rather than mixing binary-incompatible versions.
        exclude(group = "androidx.lifecycle")
    }
    implementation("androidx.lifecycle:lifecycle-process:2.9.4")
}
abstract class PrepareSchoolExtension : DefaultTask() {
    @get:InputDirectory abstract val scripts: DirectoryProperty
    @get:InputDirectory abstract val template: DirectoryProperty
    @get:OutputDirectory abstract val output: DirectoryProperty
    @TaskAction fun generate() {
        val source = scripts.get().asFile
        val assetRoot = output.get().asFile
        val dest = assetRoot.resolve("qingke-browser")
        dest.mkdirs()
        project.copy { from(source); include("*.js"); into(assetRoot) }
        project.copy { from(template); into(dest) }
        listOf("reader" to "bit-timetable-reader.js", "portal" to "bit-portal-navigation.js", "login" to "bit-login-form.js").forEach { (name, file) ->
            dest.resolve("$name.js").writeText("globalThis.qingke_$name = " + source.resolve(file).readText().trim().trimEnd(';') + ";\n")
        }
        dest.resolve("semester.js").writeText("globalThis.qingke_semester = function () { return " + source.resolve("bit-semester-labels.js").readText().trim().trimEnd(';') + "; };\n")
    }
}
val prepareSchoolExtension = tasks.register<PrepareSchoolExtension>("prepareSchoolExtension") {
    scripts.set(layout.projectDirectory.dir("src/main/scripts"))
    template.set(layout.projectDirectory.dir("src/main/extension"))
    output.set(layout.buildDirectory.dir("generated/schoolAssets"))
}
androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(prepareSchoolExtension, PrepareSchoolExtension::output)
}
