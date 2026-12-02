package cn.anlele.checkin.data.bank

import android.content.Context
import cn.anlele.checkin.data.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * 题库包的安装与读取（2026-12-02）。
 *
 * 目录结构（全部在 App 私有目录，不占外部存储）：
 *   filesDir/banks/809/current              ← 文本，写着当前版本号
 *   filesDir/banks/809/{version}/questions.json
 *   filesDir/banks/809/{version}/manifest.json
 *
 * 安装流程：下载到 .part → sha256 校验 → 解压到版本目录 → 写 current → 清理旧版本。
 * 下载完就与服务器无关了，做题全程离线。
 */
object BankRepo {
    const val BANK_ID = "809"

    @Volatile
    private var cacheQuestions: List<Question>? = null

    @Volatile
    private var cacheVersion: String? = null

    private fun root(ctx: Context): File = File(ctx.filesDir, "banks/$BANK_ID")

    private fun versionDir(ctx: Context, version: String): File = File(root(ctx), version)

    private fun currentFile(ctx: Context): File = File(root(ctx), "current")

    // ---------------------------------------------------------------- 读取

    /** 已安装的版本号；没装过返回 null。 */
    fun installedVersion(ctx: Context): String? {
        cacheVersion?.let { return it }
        val f = currentFile(ctx)
        if (!f.exists()) return null
        val v = runCatching { f.readText().trim() }.getOrNull().orEmpty()
        if (v.isBlank()) return null
        cacheVersion = v
        return v
    }

    suspend fun manifest(ctx: Context): BankManifest? = withContext(Dispatchers.IO) {
        val v = installedVersion(ctx) ?: return@withContext null
        val f = File(versionDir(ctx, v), "manifest.json")
        if (!f.exists()) return@withContext null
        runCatching { Api.json.decodeFromString<BankManifest>(f.readText()) }.getOrNull()
    }

    suspend fun questions(ctx: Context): List<Question> = withContext(Dispatchers.IO) {
        cacheQuestions?.let { return@withContext it }
        val v = installedVersion(ctx) ?: return@withContext emptyList()
        val f = File(versionDir(ctx, v), "questions.json")
        if (!f.exists()) return@withContext emptyList()
        val list = runCatching {
            Api.json.decodeFromString<List<Question>>(f.readText())
        }.getOrDefault(emptyList())
        cacheQuestions = list
        list
    }

    /** 服务器上当前版本；离线返回 null（不抛异常，界面直接用本地包）。 */
    suspend fun remote(): BankManifest? = try {
        val wrap = Api.get<BankListWrap>("/banks", cache = false)
        wrap.items.firstOrNull { it.bankId == BANK_ID } ?: wrap.items.firstOrNull()
    } catch (_: Exception) {
        null
    }

    // ---------------------------------------------------------------- 安装

    /**
     * 下载并安装。进度 0f..1f（0~0.88 下载、0.92 校验、0.96 解压、1.0 完成）。
     * 失败会删掉半包，不留垃圾。
     */
    suspend fun install(
        ctx: Context,
        m: BankManifest,
        onProgress: (Float, String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        require(m.url.isNotBlank()) { "题库包地址为空" }

        val dir = versionDir(ctx, m.version)
        val part = File(root(ctx), "${m.version}.part")
        root(ctx).mkdirs()
        if (part.exists()) part.delete()

        onProgress(0f, "正在下载")
        Api.download(m.url, part) { done, total ->
            val ratio = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
            onProgress(ratio * 0.88f, "正在下载 ${done / 1024} KB")
        }

        val actual = sha256(part)
        if (m.sha256.isNotBlank() && !actual.equals(m.sha256, ignoreCase = true)) {
            part.delete()
            throw IllegalStateException("题库包校验失败，请重试")
        }

        onProgress(0.92f, "校验通过")
        if (dir.exists()) dir.deleteRecursively()
        dir.mkdirs()
        unzip(part, dir)
        part.delete()

        onProgress(0.97f, "正在安装")
        if (!File(dir, "questions.json").exists()) {
            dir.deleteRecursively()
            throw IllegalStateException("题库包内容不完整")
        }

        currentFile(ctx).writeText(m.version)
        cacheVersion = null
        cacheQuestions = null
        cleanup(ctx, keep = m.version)

        onProgress(1f, "完成")
    }

    /** 删除全部本地题库（设置页的「清除题库」用）。 */
    fun removeAll(ctx: Context) {
        root(ctx).deleteRecursively()
        cacheVersion = null
        cacheQuestions = null
    }

    fun localBytes(ctx: Context): Long {
        val r = root(ctx)
        if (!r.exists()) return 0
        return r.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun cleanup(ctx: Context, keep: String) {
        val r = root(ctx)
        r.listFiles()?.forEach { f ->
            when {
                f.isDirectory && f.name != keep -> f.deleteRecursively()
                f.isFile && f.name.endsWith(".part") -> f.delete()
            }
        }
    }

    // ---------------------------------------------------------------- 工具

    private fun unzip(zip: File, dest: File) {
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory) {
                    val name = entry.name.substringAfterLast('/')
                    if (name == "questions.json" || name == "manifest.json") {
                        File(dest, name).outputStream().use { out ->
                            while (true) {
                                val n = zis.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                            }
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
