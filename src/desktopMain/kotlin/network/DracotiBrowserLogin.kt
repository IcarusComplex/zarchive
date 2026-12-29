package network

import com.microsoft.playwright.Playwright
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.nio.file.Files
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val POLL_MS = 500L

/**
 * Lets the user sign in on Dracoti's real login page, in an ordinary Chrome/Edge window, and picks
 * up the resulting session cookie.
 *
 * The window is a normal browser the user drives, human check included -- nothing scripts or reads
 * the page. The only connection is to the browser's own DevTools endpoint, asking which cookies
 * exist and whether the window is still open. It runs on a throwaway profile that's deleted
 * afterwards, so neither the login nor the password outlives the window.
 */
object DracotiBrowserLogin {

    /** The session cookie as name to value, or null if the user closed the window first. */
    suspend fun awaitSessionCookie(): Pair<String, String>? = withContext(Dispatchers.IO) {
        val browser = findBrowser() ?: error("Signing in needs Chrome or Edge installed.")
        val profile = Files.createTempDirectory("zarchive-dracoti-").toFile()
        var process: Process? = null
        var devTools: DevTools? = null
        try {
            process = ProcessBuilder(
                browser.path,
                "--user-data-dir=${profile.path}",
                "--remote-debugging-port=0",
                "--no-first-run",
                "--no-default-browser-check",
                "--window-size=560,900",
                "--app=${DracotiSession.ACCOUNT_URL}",
            ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()

            devTools = DevTools.connect(awaitEndpoint(profile))
            var windowSeen = false
            while (true) {
                sessionCookie(devTools)?.let { return@withContext it }
                // Checked rather than relying on the process ending: on macOS the browser keeps
                // running after its last window closes.
                val windowOpen = hasWindow(devTools) ?: return@withContext null
                if (windowSeen && !windowOpen) return@withContext null
                windowSeen = windowSeen || windowOpen
                delay(POLL_MS)
            }
            @Suppress("UNREACHABLE_CODE") null
        } finally {
            withContext(NonCancellable) {
                runCatching { devTools?.call("Browser.close") }
                process?.let { p ->
                    if (!p.waitFor(5, TimeUnit.SECONDS)) {
                        p.descendants().forEach { it.destroyForcibly() }
                        p.destroyForcibly()
                    }
                }
                // Windows can hold the profile's files for a moment after the process exits.
                for (attempt in 1..10) {
                    if (profile.deleteRecursively()) break
                    delay(300)
                }
            }
        }
    }

    private suspend fun sessionCookie(devTools: DevTools): Pair<String, String>? =
        devTools.call("Storage.getCookies")?.get("cookies")?.jsonArray?.firstNotNullOfOrNull { c ->
            val cookie = c.jsonObject
            fun field(key: String) = cookie[key]?.jsonPrimitive?.contentOrNull.orEmpty()
            (field("name") to field("value")).takeIf { (name, value) ->
                field("domain").trimStart('.') == DracotiSession.HOST && DracotiSession.isSessionCookie(name, value)
            }
        }

    /** Null once the browser itself is gone. */
    private suspend fun hasWindow(devTools: DevTools): Boolean? =
        devTools.call("Target.getTargets")?.get("targetInfos")?.jsonArray?.any {
            it.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "page"
        }

    /** With port 0 the browser picks a free port and writes it, then the socket path, to this file. */
    private suspend fun awaitEndpoint(profile: File): URI {
        val portFile = File(profile, "DevToolsActivePort")
        return withTimeoutOrNull(30_000) {
            var endpoint: URI? = null
            while (endpoint == null) {
                delay(100)
                val lines = runCatching { portFile.readLines() }.getOrDefault(emptyList())
                if (lines.size >= 2) endpoint = URI("ws://127.0.0.1:${lines[0].trim()}${lines[1].trim()}")
            }
            endpoint
        } ?: error("The login window didn't open. Please try again.")
    }

    private fun findBrowser(): File? {
        val isMac = System.getProperty("os.name").startsWith("Mac")
        val candidates = if (isMac) {
            listOf(
                "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
                "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
            )
        } else {
            listOf("Google\\Chrome\\Application\\chrome.exe", "Microsoft\\Edge\\Application\\msedge.exe").flatMap { exe ->
                listOf("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA").mapNotNull { root ->
                    System.getenv(root)?.let { "$it\\$exe" }
                }
            }
        }
        return candidates.map(::File).firstOrNull { it.isFile }
            // Neither installed: the Chromium that Playwright downloads for The Warren will do.
            ?: runCatching {
                Playwright.create().use { File(it.chromium().executablePath()) }
            }.getOrNull()?.takeIf { it.isFile }
    }

    /** Minimal client for the browser-level DevTools socket: send a command, await its result. */
    private class DevTools private constructor() : WebSocket.Listener {
        private lateinit var socket: WebSocket
        private val nextId = AtomicInteger()
        private val pending = ConcurrentHashMap<Int, CompletableDeferred<JsonObject?>>()
        private val buffer = StringBuilder()
        @Volatile private var closed = false

        /** The command's result, or null if the browser has gone away or doesn't answer. */
        suspend fun call(method: String): JsonObject? {
            if (closed) return null
            val id = nextId.incrementAndGet()
            val reply = CompletableDeferred<JsonObject?>()
            pending[id] = reply
            return try {
                socket.sendText("""{"id":$id,"method":"$method"}""", true).await()
                withTimeoutOrNull(10_000) { reply.await() }
            } catch (e: java.io.IOException) {
                null
            } finally {
                pending.remove(id)
            }
        }

        override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
            buffer.append(data)
            if (last) {
                val message = runCatching { Json.parseToJsonElement(buffer.toString()).jsonObject }.getOrNull()
                buffer.setLength(0)
                message?.get("id")?.jsonPrimitive?.intOrNull
                    ?.let { pending[it] }?.complete(message["result"]?.jsonObject)
            }
            webSocket.request(1)
            return null
        }

        override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
            shutDown()
            return null
        }

        override fun onError(webSocket: WebSocket, error: Throwable) = shutDown()

        private fun shutDown() {
            closed = true
            pending.values.forEach { it.complete(null) }
        }

        companion object {
            suspend fun connect(endpoint: URI): DevTools {
                val devTools = DevTools()
                devTools.socket = HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(endpoint, devTools).await()
                return devTools
            }
        }
    }
}
