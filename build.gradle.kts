plugins {
    java
    id("io.quarkus")
}

repositories {
    mavenCentral()
    mavenLocal()
}

val quarkusPlatformGroupId = project.property("quarkusPlatformGroupId").toString()
val quarkusPlatformArtifactId = project.property("quarkusPlatformArtifactId").toString()
val quarkusPlatformVersion = project.property("quarkusPlatformVersion").toString()

dependencies {
    implementation(enforcedPlatform("${quarkusPlatformGroupId}:${quarkusPlatformArtifactId}:${quarkusPlatformVersion}"))
    implementation(enforcedPlatform("${quarkusPlatformGroupId}:quarkus-mcp-server-bom:${quarkusPlatformVersion}"))
    implementation("io.quarkiverse.mcp:quarkus-mcp-server-stdio")
    implementation("io.quarkus:quarkus-arc")
    implementation("io.quarkus:quarkus-jackson")
    testImplementation("io.quarkus:quarkus-junit")
}

group = "com.gabrielaraujo.mcp.moodle"
version = "1.0.1"

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
}

tasks.withType<Test> {
    systemProperty("java.util.logging.manager", "org.jboss.logmanager.LogManager")
}

tasks.test {
    exclude("**/*IT.class")
}

// Conversa com o processo real via stdio (jar JVM, ou o .exe com -PmcpExe=caminho).
tasks.register<Test>("smokeTest") {
    description = "Teste de protocolo MCP stdio contra um Moodle falso local"
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    include("**/*IT.class")
    useJUnitPlatform()
    workingDir = projectDir
    systemProperty("mcp.exe", project.findProperty("mcpExe")?.toString() ?: "")
    if (project.findProperty("mcpExe") == null) {
        dependsOn("quarkusBuild")
    }
    outputs.upToDateWhen { false }
    testLogging { showStandardStreams = true }
}

// --- Distribuição Windows: jlink (runtime reduzido) + jpackage (moodle-mcp.exe) -------------
// Usa o JDK que roda o Gradle (JAVA_HOME), que precisa ser 25+. Não exige compilador C/C++.

// jpackage só aceita versões numéricas (ex.: 1.0.1), sem sufixo -SNAPSHOT
val appVersion = project.version.toString().substringBefore("-")
val jdkBin = File(System.getProperty("java.home"), "bin")
val runtimeModules = listOf(
    "java.base", "java.compiler", "java.desktop", "java.instrument", "java.logging",
    "java.management", "java.naming", "java.net.http", "java.rmi", "java.sql", "java.xml",
    "jdk.charsets", "jdk.management", "jdk.unsupported", "jdk.zipfs",
)
val jlinkDir = layout.buildDirectory.dir("jpackage/runtime")
val distDir = layout.buildDirectory.dir("dist")
val quarkusAppDir = layout.buildDirectory.dir("quarkus-app")

val jlinkRuntime = tasks.register<Exec>("jlinkRuntime") {
    description = "Gera um runtime Java reduzido com jlink"
    group = "distribution"
    inputs.property("modules", runtimeModules)
    inputs.property("javaVersion", System.getProperty("java.version"))
    outputs.dir(jlinkDir)
    doFirst {
        check(JavaVersion.current() >= JavaVersion.VERSION_25) {
            "JAVA_HOME precisa ser um JDK 25+ (atual: ${JavaVersion.current()})"
        }
        delete(jlinkDir)
    }
    commandLine(
        File(jdkBin, "jlink").path,
        "--add-modules", runtimeModules.joinToString(","),
        "--strip-debug", "--no-header-files", "--no-man-pages",
        "--compress", "zip-6",
        // GraalVM: o JIT Graal (libgraal, ~35 MB) não é necessário; o launcher usa C1 (ver -XX:-UseJVMCICompiler)
        "--exclude-files=**jvmcicompiler.dll",
        "--output", jlinkDir.get().asFile.path,
    )
}

val appImage = tasks.register<Exec>("appImage") {
    description = "Gera build/dist/moodle-mcp/ (moodle-mcp.exe de console + runtime embutido)"
    group = "distribution"
    dependsOn("quarkusBuild", jlinkRuntime)
    inputs.dir(quarkusAppDir)
    inputs.dir(jlinkDir)
    outputs.dir(distDir.map { it.dir("moodle-mcp") })
    doFirst {
        delete(distDir.get().dir("moodle-mcp"))
        distDir.get().asFile.mkdirs()
    }
    commandLine(
        File(jdkBin, "jpackage").path,
        "--type", "app-image",
        "--name", "moodle-mcp",
        "--app-version", appVersion,
        "--description", "Servidor MCP do Moodle (graduacao.mackenzie.br)",
        "--input", quarkusAppDir.get().asFile.path,
        "--main-jar", "quarkus-run.jar",
        "--runtime-image", jlinkDir.get().asFile.path,
        "--dest", distDir.get().asFile.path,
        // obrigatório: sem isso o .exe é de subsistema GUI e o stdio do MCP não funciona
        "--win-console",
        "--java-options", "-XX:+UseSerialGC",
        "--java-options", "-XX:+UnlockExperimentalVMOptions",
        "--java-options", "-XX:-UseJVMCICompiler",
        "--java-options", "-XX:TieredStopAtLevel=1",
    )
}

tasks.register<Zip>("distZip") {
    description = "Compacta build/dist/moodle-mcp/ em build/dist/moodle-mcp-<versão>-windows-x64.zip"
    group = "distribution"
    dependsOn(appImage)
    from(distDir.map { it.dir("moodle-mcp") }) {
        into("moodle-mcp")
    }
    archiveFileName.set("moodle-mcp-$appVersion-windows-x64.zip")
    destinationDirectory.set(distDir)
}
