plugins {
    id("visor.jvm.library")
}

// Skynet's own logic, kept free of Android so its tests run on the build machine, before any APK is made.
dependencies {
    testImplementation(libs.junit)
}

tasks.test {
    useJUnit()
    testLogging {
        events("passed", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
