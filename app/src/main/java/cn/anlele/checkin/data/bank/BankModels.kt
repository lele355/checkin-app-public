package cn.anlele.checkin.data.bank

import kotlinx.serialization.Serializable

/**
 * 题库包的数据结构（2026-12-02）。
 *
 * 字段与站点 `Services/QuestionBank/BankCompiler.cs` 里输出的 JSON 一一对应，
 * 全部给了默认值 —— 服务端以后加字段，旧版 App 也不会因为缺字段解不出来。
 */
@Serializable
data class BankManifest(
    val schema: Int = 1,
    val bankId: String = "",
    val title: String = "",
    val subtitle: String = "",
    val version: String = "",
    val publishedAt: String = "",
    val questionCount: Int = 0,
    val byType: Map<String, Int> = emptyMap(),
    val years: List<Int> = emptyList(),
    val questionsSha256: String = "",
    val sizeBytes: Long = 0,
    val sha256: String = "",
    val url: String = "",
    val minAppVersion: Int = 0,
    val changelog: String = "",
) {
    val sizeText: String
        get() = when {
            sizeBytes <= 0 -> "—"
            sizeBytes < 1024 -> "${sizeBytes} B"
            sizeBytes < 1024 * 1024 -> "${sizeBytes / 1024} KB"
            else -> String.format("%.1f MB", sizeBytes / 1024.0 / 1024.0)
        }
}

@Serializable
data class BankListWrap(val items: List<BankManifest> = emptyList())

/**
 * 一道题。
 *
 * `graded = false` 的是简答题：只给参考答案、不计对错、不进错题本。
 * 这里刻意不按题型写死分支 —— 统计与错题流转一律先看 graded。
 */
@Serializable
data class Question(
    val id: String,
    val type: String,
    val year: Int = 0,
    val no: Int = 0,
    val stem: String = "",
    val options: List<String>? = null,
    val answerIndex: Int? = null,
    val blanks: List<String>? = null,
    val blankCount: Int? = null,
    val answerBool: Boolean? = null,
    val answer: String? = null,
    val explain: String? = null,
    val reciteOnly: Boolean = false,
    val graded: Boolean = true,
    val quality: String = "ok",
) {
    val isChoice get() = type == "choice"
    val isBlank get() = type == "blank"
    val isJudge get() = type == "judge"
    val isEssay get() = type == "essay"

    val typeLabel: String
        get() = when (type) {
            "choice" -> "选择"
            "blank" -> "填空"
            "judge" -> "判断"
            else -> "简答"
        }

    /** 题干在列表里的单行摘要。 */
    val brief: String
        get() = stem.replace('\n', ' ').replace("____", "＿＿").trim()

    val blankCountReal: Int get() = blankCount ?: blanks?.size ?: 0
}

/** 一次作答的结果（仅内存态，落盘走 AnswerRecord）。 */
data class AnswerState(
    val picked: Int? = null,
    val filled: List<String> = emptyList(),
    val viewed: Boolean = false,
    /** null = 还没判（简答题永远 null） */
    val ok: Boolean? = null,
    val ms: Long = 0,
) {
    val answered: Boolean get() = picked != null || filled.any { it.isNotBlank() } || viewed
}

enum class PracticeMode { Sequential, Random }

data class BankQuery(
    val types: Set<String> = setOf("choice", "blank", "judge", "essay"),
    val fromYear: Int = 0,
    val toYear: Int = 9999,
    val scope: Scope = Scope.All,
    val count: Int = 20,
    val mode: PracticeMode = PracticeMode.Random,
) {
    enum class Scope { All, Wrong, Starred }
}
