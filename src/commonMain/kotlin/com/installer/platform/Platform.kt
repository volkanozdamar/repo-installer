package com.installer.platform

import com.installer.model.CommandResult
import com.installer.model.SystemEnvironment
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig

expect fun createPlatformHttpClient(block: HttpClientConfig<*>.() -> Unit = {}): HttpClient

expect fun detectSystemEnvironment(): SystemEnvironment

expect fun getEnv(name: String): String?

expect fun currentTimeMillis(): Long

expect fun runCommand(command: List<String>): CommandResult

expect fun makeExecutable(path: String): Boolean

expect fun readLineFromStdin(): String?

expect fun runBlockingMain(block: suspend () -> Unit)
