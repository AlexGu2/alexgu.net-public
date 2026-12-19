package com.alexgu.alexfocus

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/** The server answered with a problem, in words that can be shown to Alex. */
class ServerException(message: String, val status: Int) : Exception(message)

/** The server wants a login (the saved login is missing or was removed). */
class LoginNeededException : Exception("Please log in again in Settings.")

/** Something that can take a finished focus session. Lets the sending logic be tested without a server. */
fun interface FocusSink {
    fun sendFocus(session: FocusSession)
}

/** Talks to the home server's dashboard addresses. Blocking: call it off the main thread. */
class ServerClient(private val baseUrl: String, private val token: String?) : FocusSink {
    fun login(password: String, deviceName: String): String {
        val body = JSONObject().put("password", password).put("deviceName", deviceName)
        return JSONObject(request("POST", "/api/login", body)).getString("token")
    }

    fun dashboard(): Dashboard = DashboardJson.parse(request("GET", "/api/dashboard", null))

    fun trading(): Trading = TradingJson.parse(request("GET", "/api/trading", null))

    /** Asks the PC to turn the trading research autopilot "on" or "off"; a helper there does it within a minute. */
    fun switchAutopilot(wanted: String) {
        request("POST", "/api/trading/autopilot", JSONObject().put("wanted", wanted))
    }

    override fun sendFocus(session: FocusSession) {
        val body = JSONObject()
            .put("id", session.id)
            .put("startedAt", session.startedAt)
            .put("seconds", session.seconds)
            .put("plannedSeconds", session.plannedSeconds)
        request("POST", "/api/dashboard/focus", body)
    }

    fun sendWorkout(workout: Workout) {
        request("PUT", "/api/dashboard/lifts", LiftJson.toJson(workout))
    }

    fun addJob(company: String, role: String) {
        request("POST", "/api/dashboard/jobs", JSONObject().put("company", company).put("role", role))
    }

    fun deleteJob(id: Long) {
        request("DELETE", "/api/dashboard/jobs/$id", null)
    }

    fun addZetamac(score: Int) {
        request("POST", "/api/dashboard/zetamac", JSONObject().put("score", score))
    }

    fun deleteZetamac(id: Long) {
        request("DELETE", "/api/dashboard/zetamac/$id", null)
    }

    fun setChessUsername(username: String): Dashboard =
        DashboardJson.parse(request("PUT", "/api/dashboard/chess", JSONObject().put("username", username)))

    fun refreshChess(): Dashboard = DashboardJson.parse(request("POST", "/api/dashboard/chess/refresh", null))

    private fun request(method: String, path: String, body: JSONObject?): String {
        val connection = URL(baseUrl + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = CONNECT_TIMEOUT_MILLISECONDS
            connection.readTimeout = READ_TIMEOUT_MILLISECONDS
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status == 401 && path != "/api/login") throw LoginNeededException()
            if (status >= 400) throw ServerException(errorMessage(text, status), status)
            return text
        } finally {
            connection.disconnect()
        }
    }

    private fun errorMessage(text: String, status: Int): String =
        try {
            JSONObject(text).getString("error")
        } catch (_: Exception) {
            "The server answered with code $status."
        }

    companion object {
        private const val CONNECT_TIMEOUT_MILLISECONDS = 10_000
        // chess.com is asked from the server, which allows it up to 10 seconds.
        private const val READ_TIMEOUT_MILLISECONDS = 25_000

        /** A short, human reason for any failure, for showing under a button. */
        fun describe(problem: Exception): String =
            when (problem) {
                is ServerException, is LoginNeededException -> problem.message.orEmpty()
                is IOException -> "Could not reach the server. Check the connection and try again."
                else -> "Something went wrong: ${problem.message}"
            }
    }
}
