plugins {
    java
    id("com.gradleup.shadow") version "9.6.1"
}

group = "net.cit2ai"
version = project.version

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "papermc"
    }
    maven("https://maven.citizensnpcs.co/repo") {
        name = "citizens-repo"
    }
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.273-stable")
    compileOnly("net.citizensnpcs:citizensapi:2.0.44-SNAPSHOT") {
        exclude(group = "*", module = "*")
    }

    implementation("org.xerial:sqlite-jdbc:3.55.0.0")
    implementation("com.zaxxer:HikariCP:6.3.3")
    implementation("com.mysql:mysql-connector-j:9.4.0")

    testImplementation("io.papermc.paper:paper-api:26.3.build.273-stable")
    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
    testImplementation("org.slf4j:slf4j-simple:2.0.17")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.processResources {
    val pluginVersion = project.version.toString()
    filesMatching(listOf("plugin.yml", "paper-plugin.yml")) {
        expand("version" to pluginVersion)
    }
}

tasks.jar {
    archiveClassifier.set("thin")
}

tasks.shadowJar {
    archiveClassifier.set("")
    archiveFileName.set("cit2ai-${project.version}.jar")
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    mergeServiceFiles()
    relocate("com.zaxxer.hikari", "net.cit2ai.libs.hikari")
    relocate("com.mysql", "net.cit2ai.libs.mysql")
}

tasks.build {
    dependsOn(tasks.shadowJar)
}

tasks.test {
    useJUnitPlatform()
}

tasks.assemble {
    dependsOn(tasks.shadowJar)
}
