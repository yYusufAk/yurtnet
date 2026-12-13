package io.github.yyusufak.yurtnet.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** A published release: git [tag] ("v1.1.0"), where its APK can be fetched and the APK's SHA-256 (lowercase hex). */
data class Release(val tag: String, val apkUrl: String, val sha256: String)

/**
 * Reads GitHub's "latest release" JSON plus the `SHA256SUMS` asset. Release assets are named
 * `yurtnet-<x.y.z>.apk` and `SHA256SUMS` (`<hex>  yurtnet-1.1.0.apk`). Everything unexpected yields null;
 * nothing here throws.
 */
object ReleaseParser {
    const val SUMS_ASSET = "SHA256SUMS"

    private val TAG = Regex("""v?\d+(\.\d+){1,3}""")
    private val HEX64 = Regex("""[0-9a-fA-F]{64}""")

    /** The release when it is complete (tag, matching APK asset, digest for it); null otherwise. */
    fun parse(json: String, sums: String): Release? {
        val root = root(json) ?: return null
        val tag = tag(root) ?: return null
        val apkName = apkName(tag)
        val apkUrl = assetUrl(root, apkName) ?: return null
        val digest = digestFor(sums, apkName) ?: return null
        return Release(tag, apkUrl, digest)
    }

    /** The release's tag when it is a usable (published, plain x.y.z) release; used to decide before fetching the sums. */
    fun tag(json: String): String? = root(json)?.let(::tag)

    /** Download URL of the `SHA256SUMS` asset. */
    fun sumsUrl(json: String): String? = root(json)?.let { assetUrl(it, SUMS_ASSET) }

    fun apkName(tag: String): String = "yurtnet-${tag.removePrefix("v")}.apk"

    private fun root(json: String): JsonObject? =
        try {
            Json.parseToJsonElement(json) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null // SerializationException is an IllegalArgumentException
        }

    private fun tag(root: JsonObject): String? {
        if (flag(root, "draft") || flag(root, "prerelease")) return null
        val tag = string(root["tag_name"]) ?: return null
        return tag.takeIf { TAG.matches(it) }
    }

    private fun flag(root: JsonObject, key: String): Boolean = (root[key] as? JsonPrimitive)?.booleanOrNull == true

    private fun string(e: Any?): String? = (e as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun assetUrl(root: JsonObject, name: String): String? {
        val assets = root["assets"] as? JsonArray ?: return null
        for (asset in assets) {
            val o = asset as? JsonObject ?: continue
            if (string(o["name"]) != name) continue
            val url = string(o["browser_download_url"]) ?: continue
            return url // the scheme and host are the downloader's business (UpdateChecker pins them)
        }
        return null
    }

    private fun digestFor(sums: String, fileName: String): String? {
        for (line in sums.lineSequence()) {
            val trimmed = line.trim()
            val split = trimmed.indexOfFirst { it == ' ' || it == '\t' }
            if (split <= 0) continue
            val hex = trimmed.substring(0, split)
            val name = trimmed.substring(split).trim().removePrefix("*").removePrefix("./")
            if (name == fileName && HEX64.matches(hex)) return hex.lowercase()
        }
        return null
    }
}
