package com.alexgu.alexphotos

import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.nio.file.Files

/**
 * A real copy of the Node server, started on a free port with an empty data folder, so tests can check that
 * the app's own client code and the server really understand each other.
 */
class RealServer private constructor(private val process: Process, val dataDirectory: File, val port: Int) : AutoCloseable {
    val address: String get() = "http://127.0.0.1:$port"
    val photosDirectory: File get() = File(dataDirectory, "photos")

    /** Every file the server has saved, wherever it put them. */
    fun savedFiles(): List<File> = photosDirectory.walkTopDown().filter { it.isFile }.toList()

    /** Turns on the password, the way `npm run set-password` does. */
    fun setPassword(password: String) {
        val script = "import('./src/auth.ts').then(m => new m.PasswordStore(process.env.AUTH_FILE).set(process.env.NEW_PASSWORD))"
        val setter = ProcessBuilder("node", "-e", script)
            .directory(serverDirectory())
            .redirectErrorStream(true)
            .also {
                it.environment()["AUTH_FILE"] = File(dataDirectory, "auth.json").path
                it.environment()["NEW_PASSWORD"] = password
            }
            .start()
        val output = setter.inputStream.bufferedReader().readText()
        check(setter.waitFor() == 0) { "Could not set the password: $output" }
    }

    override fun close() {
        process.destroy()
        process.waitFor()
        dataDirectory.deleteRecursively()
    }

    companion object {
        private fun serverDirectory() = File("../../server").canonicalFile

        /** True when the server and Node are available, so tests can skip themselves on a machine without them. */
        fun isAvailable(): Boolean = try {
            File(serverDirectory(), "src/main.ts").exists() &&
                ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        } catch (_: IOException) {
            false
        }

        fun start(): RealServer {
            val data = Files.createTempDirectory("alex-photos-it").toFile()
            val port = ServerSocket(0).use { it.localPort }
            val process = ProcessBuilder("node", "src/main.ts")
                .directory(serverDirectory())
                .redirectErrorStream(true)
                .redirectOutput(File(data, "server.log"))
                .also {
                    it.environment()["PORT"] = port.toString()
                    it.environment()["ALEX_PHOTOS_DATA"] = data.path
                }
                .start()
            val server = RealServer(process, data, port)
            val deadline = System.currentTimeMillis() + 20_000
            while (true) {
                try {
                    ServerClient(server.address).health()
                    return server
                } catch (_: IOException) {
                    if (System.currentTimeMillis() > deadline || !process.isAlive) {
                        val log = File(data, "server.log").takeIf { it.exists() }?.readText().orEmpty()
                        server.close()
                        error("The test server did not start. Its output:\n$log")
                    }
                    Thread.sleep(150)
                }
            }
        }
    }
}
