plugins { kotlin("jvm") }

kotlin { jvmToolchain(17) }

// The tests are a plain main(), so they also run with bare kotlinc.
val coreTest by tasks.registering(JavaExec::class) {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.lantern.core.CoreTestKt")
    args(rootDir.resolve("sample-repo").absolutePath)
}
tasks.check { dependsOn(coreTest) }
