package cn.anlele.checkin.data.bank

import android.content.Context
import cn.anlele.checkin.data.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 答题记录（2026-12-02）。
 *
 * 只追加的 JSONL，一行一条，落在 filesDir/practice/records.jsonl：
 *   {"v":1,"qid":"809-c-2015-2","at":"2026-12-02T09:31:12Z","ok":false,"pick":1,"ms":12400}
 *   {"v":1,"qid":"809-x","at":"...","ev":"star"}      收藏
 *   {"v":1,"qid":"809-x","at":"...","ev":"dismiss"}   移出错题本
 *
 * 为什么不建数据库：一年重度使用约 1 万条 = 1 MB，启动全量读一遍只要几十毫秒；
 * 坏行（写到一半被杀）直接跳过，不会像事务库那样卡住整个文件。
 * 错题本不是独立数据 —— 它是「最近一次作答为错且没被 dismiss」推导出来的视图。
 */
@Serializable
data class AnswerRecord(
    val v: Int = 1,
    val qid: String = "",
    val at: String = "",
    val ok: Boolean? = null,
    val pick: Int? = null,
    val ms: Long? = null,
    val ev: String? = null,
)

data class QStat(
    val attempts: Int = 0,
    val right: Int = 0,
    val lastOk: Boolean = false,
    val lastAt: Long = 0L,
    val starred: Boolean = false,
    val dismissed: Boolean = false,
) {
    /** 进错题本：答过错、最近一次错、且没被手动移出。 */
    val wrong: Boolean get() = attempts > 0 && !lastOk && !dismissed
}

data class PracticeStats(
    val attempts: Int = 0,
    val right: Int = 0,
    val wrong: Int = 0,
    val starred: Int = 0,
    val streak: Int = 0,
    val last7: List<Int> = List(7) { 0 },
) {
    val accuracy: Int get() = if (attempts == 0) 0 else right * 100 / attempts
}

object PracticeRepo {
    @Volatile
    private var cache: MutableMap<String, QStat>? = null

    @Volatile
    private var cacheDays: MutableMap<LocalDate, Int>? = null

    private fun file(ctx: Context) = File(ctx.filesDir, "practice/records.jsonl")

    // ---------------------------------------------------------------- 读

    suspend fun load(ctx: Context): Map<String, QStat> = withContext(Dispatchers.IO) {
        ensureCache(ctx).toMap()
    }

    suspend fun statOf(ctx: Context, qid: String): QStat =
        withContext(Dispatchers.IO) { ensureCache(ctx)[qid] ?: QStat() }

    suspend fun stats(ctx: Context): PracticeStats = withContext(Dispatchers.IO) {
        val map = ensureCache(ctx)
        val days = cacheDays ?: mutableMapOf()
        val today = LocalDate.now()

        PracticeStats(
            attempts = map.values.sumOf { it.attempts },
            right = map.values.sumOf { it.right },
            wrong = map.values.count { it.wrong },
            starred = map.values.count { it.starred },
            streak = streak(days.keys),
            last7 = (6 downTo 0).map { days[today.minusDays(it.toLong())] ?: 0 },
        )
    }

    // ---------------------------------------------------------------- 写

    suspend fun record(ctx: Context, qid: String, ok: Boolean, pick: Int?, ms: Long) =
        withContext(Dispatchers.IO) {
            val at = Instant.now()
            append(ctx, AnswerRecord(qid = qid, at = at.toString(), ok = ok, pick = pick, ms = ms))

            val map = ensureCache(ctx)
            val cur = map[qid] ?: QStat()
            map[qid] = cur.copy(
                attempts = cur.attempts + 1,
                right = cur.right + if (ok) 1 else 0,
                lastOk = ok,
                lastAt = at.toEpochMilli(),
                dismissed = false,   // 又答了一次，重新回到错题本的判定里
            )

            val day = at.atZone(ZoneId.systemDefault()).toLocalDate()
            val days = cacheDays ?: mutableMapOf<LocalDate, Int>().also { cacheDays = it }
            days[day] = (days[day] ?: 0) + 1
        }

    /** 简答题：只记「看过」，不影响正确率。 */
    suspend fun markViewed(ctx: Context, qid: String) = withContext(Dispatchers.IO) {
        append(ctx, AnswerRecord(qid = qid, at = Instant.now().toString(), ev = "view"))
    }

    suspend fun setStar(ctx: Context, qid: String, on: Boolean) = withContext(Dispatchers.IO) {
        append(ctx, AnswerRecord(qid = qid, at = Instant.now().toString(), ev = if (on) "star" else "unstar"))
        val map = ensureCache(ctx)
        val cur = map[qid] ?: QStat()
        map[qid] = cur.copy(starred = on)
    }

    suspend fun dismiss(ctx: Context, qid: String) = withContext(Dispatchers.IO) {
        append(ctx, AnswerRecord(qid = qid, at = Instant.now().toString(), ev = "dismiss"))
        val map = ensureCache(ctx)
        val cur = map[qid] ?: QStat()
        map[qid] = cur.copy(dismissed = true)
    }

    suspend fun clearAll(ctx: Context) = withContext(Dispatchers.IO) {
        runCatching { file(ctx).delete() }
        cache = null
        cacheDays = null
    }

    // ---------------------------------------------------------------- 内部

    private fun ensureCache(ctx: Context): MutableMap<String, QStat> {
        cache?.let { return it }

        val map = mutableMapOf<String, QStat>()
        val days = mutableMapOf<LocalDate, Int>()
        val f = file(ctx)

        if (f.exists()) {
            f.forEachLine { line ->
                if (line.isBlank()) return@forEachLine
                val r = runCatching { Api.json.decodeFromString<AnswerRecord>(line) }.getOrNull()
                    ?: return@forEachLine
                if (r.qid.isBlank()) return@forEachLine

                val cur = map[r.qid] ?: QStat()
                when (r.ev) {
                    "star" -> map[r.qid] = cur.copy(starred = true)
                    "unstar" -> map[r.qid] = cur.copy(starred = false)
                    "dismiss" -> map[r.qid] = cur.copy(dismissed = true)
                    "view" -> Unit
                    else -> {
                        val ok = r.ok ?: true
                        map[r.qid] = cur.copy(
                            attempts = cur.attempts + 1,
                            right = cur.right + if (ok) 1 else 0,
                            lastOk = ok,
                            lastAt = parseAt(r.at),
                        )
                        dateOf(r.at)?.let { d -> days[d] = (days[d] ?: 0) + 1 }
                    }
                }
            }
        }

        cache = map
        cacheDays = days
        return map
    }

    private fun append(ctx: Context, rec: AnswerRecord) {
        val f = file(ctx)
        f.parentFile?.mkdirs()
        f.appendText(Api.json.encodeToString(AnswerRecord.serializer(), rec) + "\n")
    }

    private fun parseAt(s: String): Long =
        runCatching { Instant.parse(s).toEpochMilli() }.getOrDefault(0L)

    private fun dateOf(s: String): LocalDate? =
        runCatching { Instant.parse(s).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()

    private fun streak(days: Set<LocalDate>): Int {
        if (days.isEmpty()) return 0
        var d = LocalDate.now()
        if (d !in days) {
            d = d.minusDays(1)
            if (d !in days) return 0
        }
        var n = 0
        while (d in days) {
            n++
            d = d.minusDays(1)
        }
        return n
    }
}
