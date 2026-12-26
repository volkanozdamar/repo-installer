import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform") version "2.4.20"
    kotlin("plugin.serialization") version "2.4.20"
}

group = "com.installer"
version = (project.findProperty("appVersion")?.toString()?.takeIf { it.isNotBlank() }) ?: "1.0.0"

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
            implementation("io.ktor:ktor-client-curl:$ktorVersion")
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

tasks.register<Exec>("packageMacosArm64Dmg") {
    group = "distribution"
    description = "Build macOS Apple Silicon (arm64) .dmg installer"
    dependsOn("linkReleaseExecutableMacosArm64")
    val appVersion = project.version.toString()
    val binaryFile = layout.buildDirectory.file("bin/macosArm64/releaseExecutable/release-installer.kexe")
    val outputDmg = layout.buildDirectory.file("dist/release-installer-$appVersion-macos-arm64.dmg")
    inputs.file(binaryFile)
    inputs.file(layout.projectDirectory.file("packaging/macos/package-dmg.sh"))
    outputs.file(outputDmg)
    commandLine(
        "bash",
        layout.projectDirectory.file("packaging/macos/package-dmg.sh").asFile.absolutePath,
        appVersion,
        "arm64",
        binaryFile.get().asFile.absolutePath,
        outputDmg.get().asFile.absolutePath,
    )
}

tasks.register<Exec>("packageMacosX64Dmg") {
    group = "distribution"
    description = "Build macOS Intel (x64) .dmg installer"
    dependsOn("linkReleaseExecutableMacosX64")
    val appVersion = project.version.toString()
    val binaryFile = layout.buildDirectory.file("bin/macosX64/releaseExecutable/release-installer.kexe")
    val outputDmg = layout.buildDirectory.file("dist/release-installer-$appVersion-macos-x64.dmg")
    inputs.file(binaryFile)
    inputs.file(layout.projectDirectory.file("packaging/macos/package-dmg.sh"))
    outputs.file(outputDmg)
    commandLine(
        "bash",
        layout.projectDirectory.file("packaging/macos/package-dmg.sh").asFile.absolutePath,
        appVersion,
        "x64",
        binaryFile.get().asFile.absolutePath,
        outputDmg.get().asFile.absolutePath,
    )
}

tasks.register<Copy>("packageWindowsPortableExe") {
    group = "distribution"
    description = "Package standalone Windows x64 portable .exe"
    dependsOn("linkReleaseExecutableMingwX64")
    val appVersion = project.version.toString()
    from(layout.buildDirectory.file("bin/mingwX64/releaseExecutable/release-installer.exe"))
    into(layout.buildDirectory.dir("dist"))
    rename { "release-installer-$appVersion-windows-x64-portable.exe" }
}

tasks.register<Exec>("packageWindowsSetupExe") {
    group = "distribution"
    description = "Build Windows x64 Inno Setup installer .exe (runs on Windows)"
    dependsOn("linkReleaseExecutableMingwX64")
    val appVersion = project.version.toString()
    val binaryFile = layout.buildDirectory.file("bin/mingwX64/releaseExecutable/release-installer.exe")
    val outputDir = layout.buildDirectory.dir("dist")
    commandLine(
        "powershell",
        "-ExecutionPolicy",
        "Bypass",
        "-File",
        layout.projectDirectory.file("packaging/windows/package-exe.ps1").asFile.absolutePath,
        "-Version",
        appVersion,
        "-SourceExe",
        binaryFile.get().asFile.absolutePath,
        "-OutputDir",
        outputDir.get().asFile.absolutePath,
    )
}

tasks.register<Tar>("packageLinuxX64TarGz") {
    group = "distribution"
    description = "Package standalone Linux x64 .tar.gz archive"
    dependsOn("linkReleaseExecutableLinuxX64")
    val appVersion = project.version.toString()
    archiveBaseName.set("release-installer")
    archiveVersion.set(appVersion)
    archiveClassifier.set("linux-x64")
    archiveExtension.set("tar.gz")
    compression = Compression.GZIP
    destinationDirectory.set(layout.buildDirectory.dir("dist"))
    from(layout.buildDirectory.file("bin/linuxX64/releaseExecutable/release-installer.kexe")) {
        rename { "release-installer" }
        filePermissions {
            unix("755")
        }
    }
}

tasks.register<Exec>("packageLinuxX64AppImage") {
    group = "distribution"
    description = "Build Linux x64 .AppImage package (runs on Linux with appimagetool)"
    dependsOn("linkReleaseExecutableLinuxX64")
    val appVersion = project.version.toString()
    val binaryFile = layout.buildDirectory.file("bin/linuxX64/releaseExecutable/release-installer.kexe")
    val outputAppImage = layout.buildDirectory.file("dist/release-installer-$appVersion-linux-x64.AppImage")
    inputs.file(binaryFile)
    inputs.file(layout.projectDirectory.file("packaging/linux/package-appimage.sh"))
    outputs.file(outputAppImage)
    commandLine(
        "bash",
        layout.projectDirectory.file("packaging/linux/package-appimage.sh").asFile.absolutePath,
        appVersion,
        binaryFile.get().asFile.absolutePath,
        outputAppImage.get().asFile.absolutePath,
    )
}
