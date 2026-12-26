@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package com.installer.platform

import com.installer.model.CommandResult
import com.installer.model.CpuArch
import com.installer.model.PlatformOs
import com.installer.model.SystemEnvironment
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.alloc
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.runBlocking
import platform.posix.chmod
import platform.posix.fgets
import platform.posix.getenv
import platform.posix.gettimeofday
import platform.posix.pclose
import platform.posix.popen
import platform.posix.timeval
import kotlin.native.CpuArchitecture
import kotlin.native.Platform

actual fun createPlatformHttpClient(block: HttpClientConfig<*>.() -> Unit): HttpClient {
    return HttpClient(Darwin, block)
}

actual fun detectSystemEnvironment(): SystemEnvironment {
    val arch = when (Platform.cpuArchitecture) {
        CpuArchitecture.ARM64 -> CpuArch.ARM64
        CpuArchitecture.X64 -> CpuArch.X64
        else -> CpuArch.UNKNOWN
    }
    val homeDir = getEnv("HOME")?.takeIf { it.isNotBlank() } ?: "/tmp"
    val configDir = "$homeDir/.release-installer"
    val tempDir = (getEnv("TMPDIR")?.takeIf { it.isNotBlank() } ?: "/tmp").trimEnd('/')

    return SystemEnvironment(
        os = PlatformOs.MACOS,
        arch = arch,
        homeDir = homeDir,
        configDir = configDir,
        tempDir = tempDir,
    )
}

actual fun getEnv(name: String): String? = getenv(name)?.toKString()

actual fun currentTimeMillis(): Long = memScoped {
    val tv = alloc<timeval>()
    gettimeofday(tv.ptr, null)
    (tv.tv_sec * 1000L) + (tv.tv_usec.toLong() / 1000L)
}

actual fun runCommand(command: List<String>): CommandResult {
    if (command.isEmpty()) {
        return CommandResult(exitCode = -1, stdout = "", stderr = "Boş komut")
    }
    val shellCommand = command.joinToString(" ") { shellQuote(it) } + " 2>&1"
    val pipe = popen(shellCommand, "r")
        ?: return CommandResult(exitCode = -1, stdout = "", stderr = "Komut başlatılamadı: ${command.first()}")

    val output = StringBuilder()
    val buffer = ByteArray(4096)
    try {
        buffer.usePinned { pinned ->
            while (fgets(pinned.addressOf(0), buffer.size, pipe) != null) {
                output.append(pinned.addressOf(0).toKString())
            }
        }
    } finally {
        // pclose handled below to capture status
    }

    val rawStatus = pclose(pipe)
    val exitCode = if (rawStatus == -1) -1 else (rawStatus and 0xFF00) ushr 8
    val text = output.toString().trim()
    return if (exitCode == 0) {
        CommandResult(exitCode = 0, stdout = text, stderr = "")
    } else {
        CommandResult(exitCode = exitCode, stdout = "", stderr = text)
    }
}

actual fun makeExecutable(path: String): Boolean {
    return chmod(path, 0x1EDu.toUShort()) == 0 // 0755 octal
}

actual fun readLineFromStdin(): String? = readlnOrNull()

actual fun runBlockingMain(block: suspend () -> Unit) {
    runBlocking { block() }
}

private fun shellQuote(arg: String): String {
    return "'" + arg.replace("'", "'\\''") + "'"
}
