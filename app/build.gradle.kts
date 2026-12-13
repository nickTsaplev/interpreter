plugins {
    // Apply the shared build logic from a convention plugin.
    // The shared code is located in `buildSrc/src/main/kotlin/kotlin-jvm.gradle.kts`.
    id("buildsrc.convention.kotlin-jvm")
    kotlin("plugin.serialization") version "2.4.20"

    // Apply the Application plugin to add support for building an executable JVM application.
    application
}

dependencies {
    // Project "app" depends on project "utils". (Project paths are separated with ":", so ":utils" refers to the top-level "utils" project.)
    implementation(project(":utils"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    testImplementation(kotlin("test"))
}

application {
    // Define the Fully Qualified Name for the application main class
    // (Note that Kotlin compiles `App.kt` to a class with FQN `com.example.app.AppKt`.)
    mainClass = "ru.tsaplev.app.AppKt"
}

tasks.named<JavaExec>("run") {
    workingDir = rootProject.projectDir
    standardInput = System.`in`
}

val isNativeTarget = System.getProperty("os.name") == "Linux" &&
    System.getProperty("os.arch") in listOf("amd64", "x86_64")
val nativeCompiler = providers.environmentVariable("CC").orElse("gcc")
val nativeSanitizers = providers.gradleProperty("nativeSanitizers").map(String::toBoolean).orElse(false)
val runtimeSource = layout.projectDirectory.file("src/main/c/runtime.c")
val runtimeHeader = layout.projectDirectory.file("src/main/c/runtime.h")
val runtimeObject = layout.buildDirectory.file("native/runtime.o")

val compileNativeRuntime by tasks.registering(Exec::class) {
    description = "Compiles the reusable Linux x86-64 interpreter runtime"
    group = "build"
    onlyIf { isNativeTarget }
    inputs.files(runtimeSource, runtimeHeader)
    inputs.property("compiler", nativeCompiler)
    inputs.property("sanitizers", nativeSanitizers)
    val output = runtimeObject.get().asFile
    outputs.file(output)
    val sanitizerFlags = if (nativeSanitizers.get()) {
        listOf("-fsanitize=address,undefined", "-fno-sanitize-recover=all", "-fno-omit-frame-pointer")
    } else {
        emptyList()
    }
    commandLine(listOf(nativeCompiler.get(), "-std=c11", "-O2", "-Wall", "-Wextra", "-fPIC") +
        sanitizerFlags + listOf("-c", runtimeSource.asFile.path, "-o", output.path))
    doFirst { output.parentFile.mkdirs() }
}

if (isNativeTarget) {
    tasks.named("assemble") { dependsOn(compileNativeRuntime) }
    tasks.test {
        dependsOn(compileNativeRuntime)
        inputs.file(runtimeObject)
        systemProperty("native.cc", nativeCompiler.get())
        systemProperty("native.runtime", runtimeObject.get().asFile.path)
        systemProperty("native.sanitizers", nativeSanitizers.get())
    }
}
