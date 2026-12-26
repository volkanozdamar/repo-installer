import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform") version "2.4.20"
    kotlin("plugin.serialization") version "2.4.20"
}

group = "com.installer"
version = "1.0.0"

val ktorVersion = "3.6.3"
val coroutinesVersion = "1.11.0"
val serializationVersion = "1.13.0"
val kotlinxIoVersion = "0.9.3"

kotlin {
    applyDefaultHierarchyTemplate()

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
        testRuns["test"].executionTask.configure {
            useJUnitPlatform()
        }
    }

    macosArm64 {
        binaries {
            executable {
                entryPoint = "com.installer.main"
                baseName = "release-installer"
            }
        }
    }

    macosX64 {
        binaries {
            executable {
                entryPoint = "com.installer.main"
                baseName = "release-installer"
            }
        }
    }

    linuxX64 {
        binaries {
            executable {
                entryPoint = "com.installer.main"
                baseName = "release-installer"
            }
        }
    }

    mingwX64 {
        binaries {
            executable {
                entryPoint = "com.installer.main"
                baseName = "release-installer"
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation("io.ktor:ktor-client-core:$ktorVersion")
            implementation("io.ktor:ktor-client-content-negotiation:$ktorVersion")
            implementation("io.ktor:ktor-serialization-kotlinx-json:$ktorVersion")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:$coroutinesVersion")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:$serializationVersion")
            implementation("org.jetbrains.kotlinx:kotlinx-io-core:$kotlinxIoVersion")
        }

        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("io.ktor:ktor-client-mock:$ktorVersion")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:$coroutinesVersion")
        }

        jvmMain.dependencies {
            implementation("io.ktor:ktor-client-cio:$ktorVersion")
        }

        macosMain.dependencies {
            implementation("io.ktor:ktor-client-darwin:$ktorVersion")
        }

        linuxMain.dependencies {
            implementation("io.ktor:ktor-client-cio:$ktorVersion")
        }

        mingwMain.dependencies {
            implementation("io.ktor:ktor-client-winhttp:$ktorVersion")
        }
    }
}

tasks.register<JavaExec>("runJvm") {
    group = "application"
    description = "Run the JVM CLI application"
    val jvmCompilation = kotlin.jvm().compilations.getByName("main")
    classpath = files(
        jvmCompilation.output.allOutputs,
        jvmCompilation.runtimeDependencyFiles,
    )
    mainClass.set("com.installer.MainKt")
    standardInput = System.`in`
    val rawArgs = project.findProperty("appArgs")?.toString()
    if (!rawArgs.isNullOrBlank()) {
        args(rawArgs.split(" ").filter { it.isNotBlank() })
    }
}

tasks.register<Jar>("jvmFatJar") {
    group = "build"
    description = "Build a self-contained runnable JVM fat JAR"
    archiveBaseName.set("release-installer")
    archiveClassifier.set("all")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes["Main-Class"] = "com.installer.MainKt"
    }
    val jvmCompilation = kotlin.jvm().compilations.getByName("main")
    from(jvmCompilation.output.allOutputs)
    from({
        jvmCompilation.runtimeDependencyFiles.files
            .filter { it.name.endsWith(".jar") }
            .map { zipTree(it) }
    })
}
