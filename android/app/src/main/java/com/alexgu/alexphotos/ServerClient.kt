package com.alexgu.alexphotos

import org.json.JSONArray
import org.json.JSONObject
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap

/** What the server uses to recognise a file it already has. */
data class FileKey(val name: String, val size: Long, val takenAt: Long)

/** One file ready to send: what the server needs to know about it, and a way to read its bytes. */
class UploadSource(
    val name: String,
    val size: Long,
    val takenAt: Long,
    val mimeType: String,
    val open: () -> FileInputStream,
)

enum class UploadOutcome { UPLOADED, ALREADY_THERE }

/** What happened to a file that was sent, and which item on the server it now is. */
data class UploadResult(val outcome: UploadOutcome, val itemId: Long)

/** A photo or video as the server lists it. */
data class ServerItem(
    val id: Long,
    val name: String,
    val mimeType: String,
    val size: Long,
    val takenAt: Long,
    val hasThumbnail: Boolean,
    /** The folder the picture was in on the phone, once the phone has said; older pictures may not have one yet. */
    val folder: String? = null,
    /** The fingerprint the server worked out when the file arrived; the Backup check compares the phone's file with it. */
    val sha256: String = "",
) {
    val isVideo: Boolean get() = mimeType.startsWith("video/")
    fun key() = FileKey(name, size, takenAt)
}

/** What the server says about how much it holds and how much room it has left. */
data class ServerStats(
    val items: Int,
    val backedUpBytes: Long,
    val diskFreeBytes: Long,
    val diskTotalBytes: Long,
    val secondCopy: SecondCopyInfo = SecondCopyInfo.NOT_SET_UP,
)

/** One page of the server's list, newest first, with the total number of items on the server. */
data class ItemPage(val items: List<ServerItem>, val total: Int)

/** A problem talking to the home server, worded so a person knows what to try. */
open class ServerException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** The server wants a login and this phone has none (or the server no longer accepts it). */
class NotLoggedInException : ServerException("Please log in to the server again.")

/** What the server says about itself before anyone has logged in. [items] is only given to logged-in devices. */
data class ServerHealth(val authRequired: Boolean, val items: Int?)

/** The server could not be reached at all (no Wi-Fi, server off, wrong address). Worth trying again later. */
class ConnectionLostException(message: String, cause: Throwable? = null) : ServerException(message, cause)

class ServerClient(
    private val baseUrl: String,
    private val authToken: String = "",
    private val firstRetryWaitMilliseconds: Long = FIRST_RETRY_WAIT_MILLISECONDS,
    private val connectTimeoutMilliseconds: Int = CONNECT_TIMEOUT_MILLISECONDS,
    private val readTimeoutMilliseconds: Int = READ_TIMEOUT_MILLISECONDS,
) {
    /** Requests in progress; several files are sent at once, so there can be more than one. */
    private val activeConnections: MutableSet<HttpURLConnection> = ConcurrentHashMap.newKeySet()

    /** Cuts the requests in progress, so threads waiting on a stalled connection stop waiting at once. */
    fun abort() {
        activeConnections.forEach { it.disconnect() }
    }

    /**
     * Ends a request. After a good answer that was read to the end, the connection is left open so the next request
     * reuses it instead of paying for a new secure handshake; after a problem it is thrown away.
     */
    private fun finishRequest(connection: HttpURLConnection, wentWell: Boolean) {
        activeConnections.remove(connection)
        if (!wentWell) connection.disconnect()
    }

    /** A quick check that the address is right, and whether a login is needed. */
    fun health(): ServerHealth {
        val reply = JSONObject(request("GET", "/api/health", null))
        return ServerHealth(
            authRequired = reply.optBoolean("authRequired", false),
            items = if (reply.has("items")) reply.getInt("items") else null,
        )
    }

    /** How many items the server has; also proves the login (if any) is still accepted. */
    fun itemCount(): Int = health().items ?: throw NotLoggedInException()

    /** Logs in with the server's password and returns this device's login token. */
    fun logIn(password: String, deviceName: String): String {
        val body = JSONObject().put("password", password).put("deviceName", deviceName)
        return JSONObject(request("POST", "/api/login", body.toString())).getString("token")
    }

    /** Ends this phone's login on the server. */
    fun logOut() {
        request("POST", "/api/logout", "")
    }

    /** For each item, whether the server already has a file with the same name, size and date. */
    fun lookup(items: List<FileKey>): List<Boolean> {
        val result = mutableListOf<Boolean>()
        for (batch in items.chunked(LOOKUP_BATCH_SIZE)) {
            val body = JSONArray()
            for (item in batch) {
                body.put(JSONObject().put("name", item.name).put("size", item.size).put("takenAt", item.takenAt))
            }
            val answers = JSONObject(request("POST", "/api/lookup", body.toString())).getJSONArray("backedUp")
            for (index in 0 until answers.length()) result += answers.getBoolean(index)
        }
        return result
    }

    /** How many pictures and how many bytes the server holds, and the free and total space on its disk. */
    fun stats(): ServerStats {
        val reply = JSONObject(request("GET", "/api/status", null))
        return ServerStats(
            items = reply.getInt("items"),
            backedUpBytes = reply.getLong("backedUpBytes"),
            diskFreeBytes = reply.getLong("diskFreeBytes"),
            diskTotalBytes = reply.getLong("diskTotalBytes"),
            secondCopy = reply.optJSONObject("secondCopy")?.let { copy ->
                SecondCopyInfo(
                    configured = copy.optBoolean("configured", false),
                    running = copy.optBoolean("running", false),
                    finishedAt = if (copy.isNull("finishedAt")) null else copy.getLong("finishedAt"),
                    copied = copy.optInt("copied", 0),
                    alreadyThere = copy.optInt("alreadyThere", 0),
                    problems = copy.optInt("problems", 0),
                    firstProblem = if (copy.isNull("firstProblem")) null else copy.optString("firstProblem"),
                )
            } ?: SecondCopyInfo.NOT_SET_UP,
        )
    }

    /** The albums and Locked list the server holds (the website changes them too). */
    fun organization(): ServerOrganization {
        val reply = JSONObject(request("GET", "/api/organization", null))
        val albums = reply.getJSONObject("albums")
        val made = albums.keys().asSequence().associateWith { name -> stringsIn(albums.getJSONArray(name)).toSet() }
        return ServerOrganization(
            saved = reply.getBoolean("saved"),
            organization = Organization(CustomAlbums(made), LockedPictures(stringsIn(reply.getJSONArray("locked")).toSet())),
        )
    }

    /** Replaces the albums and Locked list on the server with the phone's. */
    fun saveOrganization(organization: Organization) {
        val albums = JSONObject()
        for ((name, keys) in organization.albums.albums) albums.put(name, JSONArray(keys.toList()))
        val body = JSONObject().put("albums", albums).put("locked", JSONArray(organization.locked.keys.toList()))
        request("PUT", "/api/organization", body.toString())
    }

    private fun stringsIn(array: JSONArray): List<String> = List(array.length()) { array.getString(it) }

    /** One page of what is backed up, newest first. */
    fun listItems(limit: Int, offset: Int): ItemPage {
        val reply = JSONObject(request("GET", "/api/items?limit=$limit&offset=$offset", null))
        return ItemPage(itemsIn(reply.getJSONArray("items")), reply.getInt("total"))
    }

    private fun itemsIn(array: JSONArray): List<ServerItem> = (0 until array.length()).map { index ->
        val item = array.getJSONObject(index)
        ServerItem(
            id = item.getLong("id"),
            name = item.getString("name"),
            mimeType = item.getString("mime"),
            size = item.getLong("size"),
            takenAt = item.getLong("takenAt"),
            hasThumbnail = item.getBoolean("hasThumbnail"),
            folder = if (item.has("folder") && !item.isNull("folder")) item.getString("folder") else null,
            sha256 = item.optString("sha256"),
        )
    }

    /** Moves an item to the server's trash, where it waits 30 days before being erased. */
    fun deleteItem(itemId: Long) {
        request("DELETE", "/api/items/$itemId", null)
    }

    /** What is in the server's trash, most recently deleted first. */
    fun listTrash(): List<ServerItem> = itemsIn(JSONObject(request("GET", "/api/trash", null)).getJSONArray("items"))

    /** Tells the server which folder on the phone a picture came from. */
    fun setFolder(itemId: Long, folder: String) {
        request("PUT", "/api/items/$itemId/folder", JSONObject().put("folder", folder).toString())
    }

    /** Takes an item out of the server's trash and back into the library. */
    fun restoreItem(itemId: Long) {
        request("POST", "/api/trash/$itemId/restore", "")
    }

    /** Gives the server a small preview picture (a JPEG) for an item it has. */
    fun uploadThumbnail(itemId: Long, jpeg: ByteArray) {
        rawRequest("PUT", "/api/items/$itemId/thumbnail", jpeg, "image/jpeg")
    }

    fun downloadThumbnail(itemId: Long): ByteArray = rawRequest("GET", "/api/items/$itemId/thumbnail", null, null)

    /** Streams the whole original into [output] in small pieces, so even a long video never has to fit in memory. */
    fun downloadOriginalTo(itemId: Long, output: OutputStream) {
        val connection = open("GET", "/api/items/$itemId/file")
        var wentWell = false
        try {
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_UNAUTHORIZED) throw NotLoggedInException()
            if (code >= 400) {
                val reply = connection.errorStream?.use { it.readBytes() } ?: ByteArray(0)
                throw ServerException(errorFrom(String(reply)) ?: "The server answered with code $code.")
            }
            connection.inputStream.use { it.copyTo(output) }
            wentWell = true
        } catch (error: IOException) {
            throw explain(error)
        } finally {
            finishRequest(connection, wentWell)
        }
    }

    /** The whole original, for photos. (Videos are played straight from [fileUrl].) */
    fun downloadOriginal(itemId: Long): ByteArray = rawRequest("GET", "/api/items/$itemId/file", null, null)

    /** Where a video player can stream an item from; it must also send [authorizationHeaders]. */
    fun fileUrl(itemId: Long): String = "$baseUrl/api/items/$itemId/file"

    val authorizationHeaders: Map<String, String>
        get() = if (authToken.isEmpty()) emptyMap() else mapOf("Authorization" to "Bearer $authToken")

    /**
     * Sends one item in pieces, continuing from wherever the server says it got to. Throws
     * [CancellationException] soon after [isCancelled] turns true; what was already sent is kept for next time.
     */
    fun upload(item: UploadSource, isCancelled: () -> Boolean, onBytesSent: (Long) -> Unit): UploadResult {
        val meta = JSONObject()
            .put("name", item.name).put("size", item.size).put("takenAt", item.takenAt).put("mimeType", item.mimeType)
        val started = JSONObject(retrying(isCancelled) { request("POST", "/api/uploads", meta.toString()) })
        val uploadId = started.getString("uploadId")
        var offset = started.getLong("offset")
        onBytesSent(offset)

        item.open().use { stream ->
            val buffer = ByteArray(PIECE_BYTES)
            var disagreements = 0
            while (offset < item.size) {
                if (isCancelled()) throw CancellationException("Backup stopped.")
                val length = minOf(PIECE_BYTES.toLong(), item.size - offset).toInt()
                stream.channel.position(offset)
                readFully(stream, buffer, length, item.name)
                val confirmed = retrying(isCancelled) { sendPiece(uploadId, offset, buffer, length) }
                if (confirmed == offset + length) disagreements = 0 else if (++disagreements > MAX_DISAGREEMENTS) {
                    throw ServerException("The server and phone disagree about how much of ${item.name} was sent.")
                }
                offset = confirmed
                onBytesSent(offset)
            }
        }

        val reply = JSONObject(retrying(isCancelled) { request("POST", "/api/uploads/$uploadId/finish", "") })
        val outcome = if (reply.getBoolean("duplicate")) UploadOutcome.ALREADY_THERE else UploadOutcome.UPLOADED
        return UploadResult(outcome, reply.getLong("id"))
    }

    /** Sends one piece and returns how many bytes of the file the server now holds. */
    private fun sendPiece(uploadId: String, offset: Long, buffer: ByteArray, length: Int): Long {
        val connection = open("PUT", "/api/uploads/$uploadId?offset=$offset")
        var wentWell = false
        try {
            // Not sent as a stream: Java turns a "401 please log in" answer to a streamed body into an unrelated
            // error. Pieces are small enough to hold in memory.
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.outputStream.use { it.write(buffer, 0, length) }
            val code = connection.responseCode
            val reply = String(readReply(connection, code))
            // A refusal that says where the server is (409) is how the phone catches up after a lost reply.
            val serverOffset = try { JSONObject(reply).optLong("offset", -1) } catch (_: Exception) { -1L }
            if (code == HttpURLConnection.HTTP_OK || (code == HttpURLConnection.HTTP_CONFLICT && serverOffset >= 0)) {
                wentWell = true
                return serverOffset
            }
            if (code == HttpURLConnection.HTTP_UNAUTHORIZED) throw NotLoggedInException()
            throw ServerException(errorFrom(reply) ?: "The server refused part of the file (code $code).")
        } catch (error: IOException) {
            throw explain(error)
        } finally {
            finishRequest(connection, wentWell)
        }
    }

    /** Tries again after a short wait when the connection drops, so a brief Wi-Fi hiccup doesn't stop a backup. */
    private fun <T> retrying(isCancelled: () -> Boolean, action: () -> T): T {
        var wait = firstRetryWaitMilliseconds
        for (attempt in 1..MAX_ATTEMPTS) {
            try {
                return action()
            } catch (error: ConnectionLostException) {
                if (attempt == MAX_ATTEMPTS) throw error
                sleepUnlessCancelled(wait, isCancelled)
                wait *= 2
            }
        }
        throw IllegalStateException("unreachable")
    }

    private fun sleepUnlessCancelled(milliseconds: Long, isCancelled: () -> Boolean) {
        var slept = 0L
        while (slept < milliseconds) {
            if (isCancelled()) throw CancellationException("Backup stopped.")
            Thread.sleep(SLEEP_STEP_MILLISECONDS)
            slept += SLEEP_STEP_MILLISECONDS
        }
    }

    private fun readFully(stream: FileInputStream, buffer: ByteArray, length: Int, name: String) {
        var filled = 0
        while (filled < length) {
            val count = stream.read(buffer, filled, length - filled)
            if (count < 0) throw IOException("$name changed while it was being sent.")
            filled += count
        }
    }

    private fun open(method: String, path: String): HttpURLConnection {
        val connection = URL(baseUrl + path).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = connectTimeoutMilliseconds
        connection.readTimeout = readTimeoutMilliseconds
        if (authToken.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer $authToken")
        activeConnections += connection
        return connection
    }

    private fun request(method: String, path: String, body: String?): String =
        String(rawRequest(method, path, body?.toByteArray(), if (body != null) "application/json" else null))

    private fun rawRequest(method: String, path: String, body: ByteArray?, contentType: String?): ByteArray {
        val connection = open(method, path)
        var wentWell = false
        try {
            if (body != null) {
                connection.doOutput = true
                if (contentType != null) connection.setRequestProperty("Content-Type", contentType)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val reply = readReply(connection, code)
            // The login request itself answers 401 for a wrong password, with the server's own wording.
            if (code == HttpURLConnection.HTTP_UNAUTHORIZED && path != "/api/login") throw NotLoggedInException()
            if (code >= 400) throw ServerException(errorFrom(String(reply)) ?: "The server answered with code $code.")
            wentWell = true
            return reply
        } catch (error: IOException) {
            throw explain(error)
        } finally {
            finishRequest(connection, wentWell)
        }
    }

    private fun readReply(connection: HttpURLConnection, code: Int): ByteArray =
        (if (code < 400) connection.inputStream else connection.errorStream)?.use { it.readBytes() } ?: ByteArray(0)

    private fun errorFrom(reply: String): String? =
        try {
            JSONObject(reply).optString("error").ifEmpty { null }
        } catch (_: Exception) {
            null
        }

    /**
     * Anything that goes wrong in the connection itself (refused, timed out, dropped halfway, cut off) means the
     * server is unreachable right now. Problems the server reports in its own words stay [ServerException]s.
     */
    private fun explain(error: IOException): IOException = when (error) {
        is ServerException -> error
        is UnknownHostException, is SocketTimeoutException, is SocketException ->
            ConnectionLostException(
                "Could not reach the server at $baseUrl. Is it running, and is the phone on the same Wi-Fi?",
                error,
            )
        else -> ConnectionLostException("The connection to the server was lost.", error)
    }

    companion object {
        private const val LOOKUP_BATCH_SIZE = 500
        private const val PIECE_BYTES = 8 * 1024 * 1024
        private const val CONNECT_TIMEOUT_MILLISECONDS = 8_000
        private const val READ_TIMEOUT_MILLISECONDS = 60_000
        private const val MAX_ATTEMPTS = 4
        const val FIRST_RETRY_WAIT_MILLISECONDS = 1_000L
        private const val SLEEP_STEP_MILLISECONDS = 250L
        private const val MAX_DISAGREEMENTS = 5
    }
}
