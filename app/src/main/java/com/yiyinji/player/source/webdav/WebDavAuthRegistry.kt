package com.yiyinji.player.source.webdav

import com.yiyinji.player.model.WebDavConfig
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import java.nio.charset.StandardCharsets

/**
 * 内存中的 WebDAV 认证注册表：
 * - 按 URL 前缀精确匹配（scheme + host + port + normalizedBasePath），绝不向非目标主机泄露凭证；
 * - 使用 @Volatile 不可变快照原子替换，杜绝并发更新瞬间丢凭证；
 * - 供 PlaybackService（ExoPlayer 流式播放）、Coil（远程封面加载）与 WebDavClient 共用。
 */
object WebDavAuthRegistry {
    private data class Entry(
        val configId: String,
        val normalizedBasePrefix: String,
        val scheme: String,
        val host: String,
        val port: Int,
        val authHeader: String,
    )

    @Volatile
    private var entries: List<Entry> = emptyList()

    fun updateConfigs(configs: List<WebDavConfig>) {
        val next = ArrayList<Entry>()
        for (cfg in configs) {
            if (!cfg.enabled) continue
            if (cfg.username.isBlank() && cfg.password.isBlank()) continue
            val parsed = normalizeBaseUrl(cfg.baseUrl).toHttpUrlOrNull() ?: continue
            val basePrefix = buildBasePrefix(parsed)
            val header = Credentials.basic(cfg.username, cfg.password, StandardCharsets.UTF_8)
            next.add(
                Entry(
                    configId = cfg.id,
                    normalizedBasePrefix = basePrefix,
                    scheme = parsed.scheme.lowercase(),
                    host = parsed.host.lowercase(),
                    port = parsed.port,
                    authHeader = header,
                ),
            )
        }
        // 较长路径前缀优先匹配
        next.sortByDescending { it.normalizedBasePrefix.length }
        entries = next.toList()
    }

    fun authHeaderFor(url: HttpUrl): String? {
        val scheme = url.scheme.lowercase()
        val host = url.host.lowercase()
        val port = url.port
        val fullPrefix = buildBasePrefix(url)
        for (e in entries) {
            if (e.scheme == scheme && e.host == host && e.port == port) {
                if (fullPrefix == e.normalizedBasePrefix || fullPrefix.startsWith(e.normalizedBasePrefix)) {
                    return e.authHeader
                }
            }
        }
        return null
    }

    fun authHeaderForConfig(configId: String): String? =
        entries.firstOrNull { it.configId == configId }?.authHeader

    fun createAuthInterceptor(): Interceptor = Interceptor { chain ->
        val req = chain.request()
        if (req.header("Authorization") != null) {
            return@Interceptor chain.proceed(req)
        }
        val header = authHeaderFor(req.url)
        if (header != null) {
            chain.proceed(req.newBuilder().header("Authorization", header).build())
        } else {
            chain.proceed(req)
        }
    }

    private fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim()
        val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return if (withScheme.endsWith("/")) withScheme else "$withScheme/"
    }

    private fun buildBasePrefix(url: HttpUrl): String {
        val path = url.encodedPath.ifBlank { "/" }
        val normPath = if (path.endsWith("/")) path else "$path/"
        return "${url.scheme.lowercase()}://${url.host.lowercase()}:${url.port}$normPath"
    }
}
