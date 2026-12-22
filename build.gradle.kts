plugins {
    id("java-library")
    id("application")
}

group = "org.endstone"
version = "0.9.0"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

dependencies {
    // Public plugin/frontend contracts expose Bedrock packet and codec types. Publish those
    // dependencies on the API variant so an addon can compile against Endlink without copying or
    // bundling Endlink's runtime libraries into its own jar.
    api("org.cloudburstmc.protocol:bedrock-codec")
    api("org.cloudburstmc.protocol:bedrock-connection")
    implementation("dev.kastle.netty:transport-nethernet")
    runtimeOnly("dev.opencollab:libdatachannel-java-arch-detect:0.24.6.0-20261029.091642-10")
    runtimeOnly("org.slf4j:slf4j-simple:2.0.17")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass.set("org.endstone.proxy.Endlink")
}

tasks.withType<Jar>().configureEach {
    manifest {
        attributes["Implementation-Title"] = "Endlink"
        attributes["Implementation-Version"] = project.version
        attributes["Endlink-Plugin-API-Version"] = "2"
    }
}

// Ship the documented config template inside the jar. Only the jar is uploaded to a backend, so
// this file is the ONLY configuration documentation that reaches production — ProxyConfig writes it
// verbatim the first time it starts without a config. Keeping the single copy at the project root
// means the version people read in the repo is byte-for-byte the version they get on the server.
tasks.processResources {
    from("config.example.properties")
}

val standaloneJar by tasks.registering(Jar::class) {
    group = "build"
    description = "Builds a single runnable Endlink jar for distribution."
    archiveFileName.set("Endlink.jar")
    destinationDirectory.set(layout.projectDirectory.dir("dist"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    manifest {
        attributes["Main-Class"] = application.mainClass.get()
    }

    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.exists() }
            .map { if (it.isDirectory) it else zipTree(it) }
    })

    exclude(
        "META-INF/*.DSA",
        "META-INF/*.RSA",
        "META-INF/*.SF"
    )
}

tasks.named("assemble") {
    dependsOn(standaloneJar)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("bedrock.traceSize", "32")
    systemProperty("proxy.traceDir", layout.buildDirectory.dir("packet-trace").get().asFile.path)

    // Some tests exercise the real login validator, and CloudburstMC's EncryptionUtils fetches Mojang's
    // discovery document over HTTPS in its static initialiser. Tests are forked, so a truststore
    // override on the Gradle JVM does not reach them — forward it explicitly. Needed on machines where
    // TLS is intercepted (Norton does this here); those tests skip themselves when it is absent rather
    // than failing, so nothing depends on this being set.
    // javabridge.viaProxyJar opts into the end-to-end Java join test, which needs a ViaProxy.jar that
    // is too large to vendor. Without it that test skips.
    for (key in listOf(
        "javax.net.ssl.trustStore",
        "javax.net.ssl.trustStorePassword",
        "javabridge.viaProxyJar",
        "proxy.logPackets",
        "proxy.traceBridgeDatagrams",
        "org.slf4j.simpleLogger.defaultLogLevel"
    )) {
        System.getProperty(key)?.let { systemProperty(key, it) }
    }
}
