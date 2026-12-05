plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    // Pure-Java Ed25519 (no Android Keystore / platform provider dependency), needed because
    // java.security's native "Ed25519" algorithm isn't available before Android API 33 and
    // minSdk here is 26 (spec section 4.5: OFFICIAL_CRYPTO signatures must verify everywhere).
    implementation("net.i2p.crypto:eddsa:0.3.0")

    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}
