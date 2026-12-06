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

    // Pure-Java X25519 (Diffie-Hellman key agreement) for per-contact Direct Message keys
    // (spec gives every "rodzina" one shared K_rodzina for group status/text; this adds an
    // actual pairwise secret between exactly two devices, unreadable by the rest of the
    // family, for the "wyślij prywatnie" feature). java.security's "X25519" KeyAgreement only
    // exists from Android API 31+, and minSdk here is 26, so this uses BouncyCastle's raw
    // (non-JCE-provider) agreement classes instead, same reasoning as the Ed25519 dependency above.
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")

    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}
