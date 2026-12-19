package com.alexgu.alexfocus

import org.json.JSONArray
import org.json.JSONObject

data class Job(val id: Long, val company: String, val role: String, val appliedAt: Long)

data class ZetamacScore(val id: Long, val score: Int, val playedAt: Long)

/** The current rating for one kind of chess game, and the best ever when chess.com says. */
data class ChessMode(val rating: Int, val best: Int?)

/** A rating as it was on one day, kept by the server so a history builds up. `day` is "2026-11-16". */
data class ChessSnapshot(val day: String, val mode: String, val rating: Int)

data class Chess(
    val username: String?,
    /** Latest ratings by kind of game ("rapid", "blitz", "bullet", "daily"); empty until chess.com has been asked. */
    val ratings: Map<String, ChessMode>,
    val history: List<ChessSnapshot>,
)

/** Everything the server's dashboard holds, as one answer. */
data class Dashboard(
    val focus: List<FocusSession>,
    val jobs: List<Job>,
    val zetamac: List<ZetamacScore>,
    val chess: Chess,
)

/** Reads the server's `/api/dashboard` answer. */
object DashboardJson {
    fun parse(text: String): Dashboard {
        val root = JSONObject(text)
        return Dashboard(
            focus = objects(root.getJSONArray("focus")).map {
                FocusSession(
                    id = it.getString("id"),
                    startedAt = it.getLong("startedAt"),
                    seconds = it.getInt("seconds"),
                    plannedSeconds = it.getInt("plannedSeconds"),
                    uploaded = true,
                )
            },
            jobs = objects(root.getJSONArray("jobs")).map {
                Job(it.getLong("id"), it.getString("company"), it.getString("role"), it.getLong("appliedAt"))
            },
            zetamac = objects(root.getJSONArray("zetamac")).map {
                ZetamacScore(it.getLong("id"), it.getInt("score"), it.getLong("playedAt"))
            },
            chess = chess(root.getJSONObject("chess")),
        )
    }

    private fun chess(json: JSONObject): Chess {
        val latest = json.optJSONObject("latest")
        val ratingsJson = latest?.optJSONObject("ratings")
        val ratings = LinkedHashMap<String, ChessMode>()
        if (ratingsJson != null) {
            for (mode in ratingsJson.keys()) {
                val entry = ratingsJson.getJSONObject(mode)
                ratings[mode] = ChessMode(entry.getInt("rating"), if (entry.isNull("best")) null else entry.getInt("best"))
            }
        }
        return Chess(
            username = if (json.isNull("username")) null else json.getString("username"),
            ratings = ratings,
            history = objects(json.getJSONArray("history")).map {
                ChessSnapshot(it.getString("day"), it.getString("mode"), it.getInt("rating"))
            },
        )
    }

    private fun objects(array: JSONArray): List<JSONObject> = (0 until array.length()).map { array.getJSONObject(it) }
}
