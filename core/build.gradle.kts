plugins {
    id("kmp-library-convention")
}

version = libs.versions.aqueue.get()

dependencies {
    commonMainImplementation(libs.coroutines)

    commonTestImplementation(kotlin("test"))
    commonTestImplementation(libs.coroutines.test)
    jvmTestImplementation(libs.lincheck)
}
