package com.lieqijun.autoflow

import java.util.concurrent.TimeUnit

object RootShell {
    data class Result(val exitCode: Int, val stdout: String, val stderr: String) {
        val ok: Boolean get() = exitCode == 0
        val output: String get() = if (stdout.isNotBlank()) stdout else stderr
    }

    fun quote(arg: String): String = "'" + arg.replace("'", "'\\''") + "'"

    fun exec(command: String, root: Boolean = true, timeoutMs: Long = 8000): Result {
        if (command.isBlank()) return Result(-1, "", "命令为空")
        return try {
            val commandLine = if (root) arrayOf("su", "-c", command) else arrayOf("sh", "-c", command)
            val process = ProcessBuilder(*commandLine).start()
            val out = StringBuilder()
            val err = StringBuilder()
            val outThread = Thread {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line -> out.append(line).append('\n') }
                }
            }
            val errThread = Thread {
                process.errorStream.bufferedReader().useLines { lines ->
                    lines.forEach { line -> err.append(line).append('\n') }
                }
            }
            outThread.start()
            errThread.start()
            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) process.destroyForcibly()
            outThread.join(1000)
            errThread.join(1000)
            Result(
                exitCode = if (finished) process.exitValue() else -1,
                stdout = out.toString().trim(),
                stderr = err.toString().trim() + if (finished) "" else "\n命令超时"
            )
        } catch (e: Exception) {
            Result(-1, "", e.message ?: "执行失败")
        }
    }

    fun isRootAvailable(): Boolean = exec("id", timeoutMs = 5000).stdout.startsWith("uid=0")
}
