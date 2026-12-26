@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package com.installer.platform

import com.installer.model.CommandResult
import com.installer.model.CpuArch
import com.installer.model.PlatformOs
import com.installer.model.SystemEnvironment
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.winhttp.WinHttp
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.runBlocking
import platform.posix._pclose
import platform.posix._popen
import platform.posix.fgets
import platform.posix.getenv
import platform.posix.time
import platform.windows.CP_UTF8
import platform.windows.SetConsoleCP
import platform.windows.SetConsoleOutputCP
import kotlin.native.CpuArchitecture
import kotlin.native.Platform

actual fun createPlatformHttpClient(block: HttpClientConfig<*>.() -> Unit): HttpClient {
    return HttpClient(WinHttp, block)
}

actual fun detectSystemEnvironment(): SystemEnvironment {
    val arch = when (Platform.cpuArchitecture) {
        CpuArchitecture.ARM64 -> CpuArch.ARM64
        CpuArchitecture.X64 -> CpuArch.X64
        else -> CpuArch.X64
    }
    val homeDir = getEnv("USERPROFILE")?.takeIf { it.isNotBlank() }
        ?: getEnv("HOME")?.takeIf { it.isNotBlank() }
        ?: "C:\\Users\\Public"
    val localAppData = getEnv("LOCALAPPDATA")?.takeIf { it.isNotBlank() } ?: homeDir
    val configDir = "$localAppData\\ReleaseInstaller"
    val tempDir = (getEnv("TEMP") ?: getEnv("TMP") ?: "C:\\Windows\\Temp").trimEnd('\\')

    return SystemEnvironment(
        os = PlatformOs.WINDOWS,
        arch = arch,
        homeDir = homeDir,
        configDir = configDir,
        tempDir = tempDir,
    )
}

actual fun getEnv(name: String): String? = getenv(name)?.toKString()

actual fun currentTimeMillis(): Long = time(null) * 1000L

actual fun runCommand(command: List<String>): CommandResult {
    if (command.isEmpty()) {
        return CommandResult(exitCode = -1, stdout = "", stderr = "Boş komut")
    }
    val rawCmdLine = command.joinToString(" ") { windowsQuote(it) } + " 2>&1"
    val cmdLine = if (rawCmdLine.startsWith("\"")) "\"$rawCmdLine\"" else rawCmdLine
    val pipe = _popen(cmdLine, "r")
        ?: return CommandResult(exitCode = -1, stdout = "", stderr = "Komut başlatılamadı: ${command.first()}")

    val output = StringBuilder()
    val buffer = ByteArray(4096)
    buffer.usePinned { pinned ->
        while (fgets(pinned.addressOf(0), buffer.size, pipe) != null) {
            output.append(pinned.addressOf(0).toKString())
        }
    }

    val exitCode = _pclose(pipe)
    val text = output.toString().trim()
    return if (exitCode == 0) {
        CommandResult(exitCode = 0, stdout = text, stderr = "")
    } else {
        CommandResult(exitCode = exitCode, stdout = "", stderr = text)
    }
}

actual fun makeExecutable(path: String): Boolean = true

actual fun readLineFromStdin(): String? = readlnOrNull()

actual fun runBlockingMain(block: suspend () -> Unit) {
    SetConsoleOutputCP(CP_UTF8.toUInt())
    SetConsoleCP(CP_UTF8.toUInt())
    runBlocking { block() }
}

private fun windowsQuote(arg: String): String {
    if (arg.isEmpty()) return "\"\""
    val needsQuotes = arg.any { it == ' ' || it == '\t' || it == '"' }
    return if (!needsQuotes) arg else "\"" + arg.replace("\"", "\\\"") + "\""
}
