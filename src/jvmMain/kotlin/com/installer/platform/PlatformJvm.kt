package com.installer.platform

import com.installer.model.CommandResult
import com.installer.model.CpuArch
import com.installer.model.PlatformOs
import com.installer.model.SystemEnvironment
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.cio.CIO
import kotlinx.coroutines.runBlocking
import java.io.File

actual fun createPlatformHttpClient(block: HttpClientConfig<*>.() -> Unit): HttpClient {
    return HttpClient(CIO, block)
}

actual fun detectSystemEnvironment(): SystemEnvironment {
    val osName = System.getProperty("os.name").orEmpty().lowercase()
    val os = when {
        osName.contains("mac") || osName.contains("darwin") -> PlatformOs.MACOS
        osName.contains("win") -> PlatformOs.WINDOWS
        osName.contains("nux") || osName.contains("nix") -> PlatformOs.LINUX
        else -> PlatformOs.UNKNOWN
    }

    val archName = System.getProperty("os.arch").orEmpty().lowercase()
    val arch = when {
        archName.contains("aarch64") || archName.contains("arm64") -> CpuArch.ARM64
        archName.contains("64") || archName.contains("amd64") || archName.contains("x86_64") -> CpuArch.X64
        else -> CpuArch.UNKNOWN
    }

    val homeDir = System.getProperty("user.home").orEmpty().ifBlank { "." }
    val configDir = when (os) {
        PlatformOs.WINDOWS -> {
            val localAppData = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() } ?: homeDir
            "$localAppData\\ReleaseInstaller"
        }

        else -> "$homeDir/.release-installer"
    }
    val tempDir = System.getProperty("java.io.tmpdir").orEmpty().trimEnd('/', '\\').ifBlank { "/tmp" }

    return SystemEnvironment(
        os = os,
        arch = arch,
        homeDir = homeDir,
        configDir = configDir,
        tempDir = tempDir,
    )
}

actual fun getEnv(name: String): String? = System.getenv(name)

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun runCommand(command: List<String>): CommandResult {
    return runCatching {
        val process = ProcessBuilder(command).start()
        var stdout = ""
        var stderr = ""
        val outThread = Thread {
            stdout = process.inputStream.bufferedReader().use { it.readText() }
        }
        val errThread = Thread {
            stderr = process.errorStream.bufferedReader().use { it.readText() }
        }
        outThread.start()
        errThread.start()
        val exitCode = process.waitFor()
        outThread.join()
        errThread.join()
        CommandResult(exitCode = exitCode, stdout = stdout.trim(), stderr = stderr.trim())
    }.getOrElse { err ->
        CommandResult(exitCode = -1, stdout = "", stderr = err.message ?: err.toString())
    }
}

actual fun makeExecutable(path: String): Boolean {
    return runCatching { File(path).setExecutable(true, false) }.getOrDefault(false)
}

actual fun readLineFromStdin(): String? = readlnOrNull()

actual fun runBlockingMain(block: suspend () -> Unit) {
    runBlocking { block() }
}
