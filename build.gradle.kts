plugins {
    java
}

group = "com.saltgranule"
version = "0.2.0"

java.toolchain.languageVersion = JavaLanguageVersion.of(25)

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://jitpack.io")
}

val sqliteVersion = "3.54.1.0"

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.273-stable")
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1")
    compileOnly("org.xerial:sqlite-jdbc:$sqliteVersion") // loaded at runtime via plugin.yml `libraries`

    testImplementation("org.xerial:sqlite-jdbc:$sqliteVersion")
    testImplementation("com.google.code.gson:gson:2.14.0") // Paper ships it at runtime
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.processResources {
    inputs.property("version", version) // so a version bump rebuilds plugin.yml
    filesMatching("plugin.yml") { expand("version" to version, "sqliteVersion" to sqliteVersion) }
}

tasks.test {
    useJUnitPlatform()
}

// Every build drops the jar into the local test server.
val deployLocal by tasks.registering(Copy::class) {
    doFirst { delete(fileTree("localserver/plugins") { include("SMPCore-*.jar") }) } // an old version's jar would load twice
    from(tasks.jar)
    into("localserver/plugins")
}
tasks.build { finalizedBy(deployLocal) }

tasks.withType<JavaCompile> { options.compilerArgs.add("-Xlint:deprecation") }
