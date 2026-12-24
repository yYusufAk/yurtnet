package io.github.yyusufak.yurtnet.core

import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class BizClient(http: OkHttpClient, private val base: HttpUrl = BASE) : BizApi {
    // A request that files something must never be sent twice behind our back.
    private val http = http.newBuilder().retryOnConnectionFailure(false).followRedirects(false).build()

    override suspend fun signInUrl(): BizResult<String> = call("Account/GetLoginData") { root ->
        val url = root.text("loginUrl")?.toHttpUrlOrNull()
        if (url != null && url.isHttps && isGsb(url.host)) BizResult.Ok(url.toString()) else BizResult.Failed
    }

    override suspend fun openSession(signInToken: String): BizResult<BizSession> =
        call("Account/VerifyToken", body = buildJsonObject { put("token", signInToken) }) { root ->
            val token = root.text("token")
            if (token == null) BizResult.Refused(root.text("resultMessage")) else BizResult.Ok(BizSession(token, expiry(token)))
        }

    override suspend fun student(token: String): BizResult<Student> = call("KYK/OgrenciDetay", token) { root ->
        val data = root["data"] as? JsonObject ?: return@call BizResult.Refused(root.text("resultMessage"))
        val addresses = (data["ogrencI_IZINLER_EVCI"] as? JsonArray).orEmpty().mapNotNull { row ->
            val o = row as? JsonObject ?: return@mapNotNull null
            LeaveAddress(o.text("id") ?: return@mapNotNull null, o.text("adres") ?: return@mapNotNull null, o.text("ilfk"))
        }
        BizResult.Ok(Student(data["yurt"].let { it != null && it !is JsonNull }, data.text("mesaj"), addresses.reversed()))
    }

    override suspend fun leaves(token: String): BizResult<List<Leave>> = call("KYK/IzinTalepListesi", token) { root ->
        when (val data = root["data"]) {
            is JsonArray -> {
                val leaves = data.mapNotNull(::leave).sortedByDescending { it.range.start }
                // Rows we cannot read must not pass for "no leaves".
                if (leaves.isEmpty() && data.isNotEmpty()) BizResult.Failed else BizResult.Ok(leaves)
            }
            null, JsonNull -> BizResult.Ok(emptyList())
            else -> BizResult.Failed
        }
    }

    override suspend fun leaveDays(token: String): BizResult<LeaveDays?> = call("KYK/IzinGunSayisi", token) { root ->
        val parts = root.text("data")?.split("/")?.map { it.trim().toIntOrNull() }
        val used = parts?.getOrNull(0)
        val total = parts?.getOrNull(1)
        BizResult.Ok(if (used != null && total != null) LeaveDays(used, total) else null)
    }

    override suspend fun cities(token: String): BizResult<List<BizCity>> = call("KYK/IlListesiGetir", token) { root ->
        val rows = root["data"] as? JsonArray ?: return@call BizResult.Failed
        BizResult.Ok(
            rows.mapNotNull { row ->
                val o = row as? JsonObject ?: return@mapNotNull null
                BizCity(o.text("id") ?: return@mapNotNull null, o.text("iL_AD") ?: return@mapNotNull null)
            },
        )
    }

    override suspend fun addAddress(token: String, cityId: String, text: String): BizResult<Unit> =
        call("KYK/OgrenciAdresKaydet", token, buildJsonObject { put("ilId", cityId); put("adresMetni", text) }) { root ->
            if (refused(root)) BizResult.Refused(message(root)) else BizResult.Ok(Unit)
        }

    override suspend fun requestLeave(token: String, request: LeaveRequest): BizResult<String?> {
        val body = buildJsonObject {
            put("baslangic", wire(request.range.start))
            put("bitis", wire(request.range.end))
            put("aciklama", request.note)
            put("telefon", request.phone)
            put("evciId", request.addressId)
        }
        return call("KYK/IzinTalepKaydet", token, body) { root ->
            val success = (root["data"] as? JsonObject)?.flag("success")
            when {
                success == true -> BizResult.Ok(message(root))
                success == false || refused(root) -> BizResult.Refused(message(root))
                else -> BizResult.Failed // an answer we cannot read is not a success
            }
        }
    }

    override suspend fun cancelRequest(token: String, requestId: String) = change("KYK/IzinTalepSil", token, requestId)

    override suspend fun endLeave(token: String, leaveId: String) = change("KYK/IzinBoz", token, leaveId)

    private suspend fun change(path: String, token: String, id: String): BizResult<Unit> {
        // The list came with numeric ids, so they go back as numbers.
        val number = id.toLongOrNull()
        val body = buildJsonObject { if (number != null) put("id", number) else put("id", id) }
        return call(path, token, body) { root ->
            // The answer is the new list, or an object whose message says why not.
            if (refused(root)) BizResult.Refused(message(root)) else BizResult.Ok(Unit)
        }
    }

    private fun refused(root: JsonObject): Boolean =
        (root["data"] as? JsonObject)?.flag("success") == false || (root.number("resultType") ?: 0) != 0

    private fun message(root: JsonObject): String? = (root["data"] as? JsonObject)?.text("message") ?: root.text("resultMessage")

    /** GET without [body], POST with it. */
    private suspend fun <T> call(
        path: String,
        token: String? = null,
        body: JsonObject? = null,
        read: (JsonObject) -> BizResult<T>,
    ): BizResult<T> {
        val request = Request.Builder().url(base.newBuilder().addPathSegments(path).build()).header("Accept", "application/json")
        if (token != null) request.header("Authorization", "Bearer $token")
        if (body != null) request.post(body.toString().toRequestBody(JSON))
        return try {
            runInterruptible(Dispatchers.IO) {
                http.newCall(request.build()).execute().use { response ->
                    val root = json(response.body?.string().orEmpty())
                    when {
                        response.code == 401 -> BizResult.SignedOut
                        response.isSuccessful && root != null -> read(root)
                        // A rejected form (400) explains itself; anything else is a fault on the way.
                        response.code == 400 && root != null && message(root) != null -> BizResult.Refused(message(root))
                        else -> BizResult.Failed
                    }
                }
            }
        } catch (e: IOException) {
            BizResult.Failed
        } catch (e: IllegalArgumentException) {
            BizResult.Failed // a token that cannot be a header value
        }
    }

    /** A whole number; GSB writes some of them as `1.0`. */
    private fun JsonObject.number(key: String): Int? =
        (this[key] as? JsonPrimitive)?.doubleOrNull?.takeIf { it % 1.0 == 0.0 }?.toInt()

    private fun leave(row: JsonElement): Leave? {
        val o = row as? JsonObject ?: return null
        val start = day(o.text("baslangictarihi")) ?: return null
        val end = day(o.text("bitistarihi")) ?: return null
        val status = when (o.number("durum")) {
            1 -> LeaveStatus.PENDING
            2 -> LeaveStatus.APPROVED
            4 -> LeaveStatus.CANCELLED
            null -> return null
            else -> LeaveStatus.REJECTED
        }
        return Leave(o.text("id"), o.text("izinid"), LeaveRange(start, end), status)
    }

    companion object {
        val BASE: HttpUrl = "https://gsbbizapi.gsb.gov.tr/".toHttpUrl()
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val TURKEY = ZoneId.of("Europe/Istanbul")

        private fun isGsb(host: String) = host == "gsb.gov.tr" || host.endsWith(".gsb.gov.tr")

        /**
         * The one-time token in the address the sign-in ends on (`https://biz.gsb.gov.tr/edevlet?token=…`), or null
         * for every other address.
         */
        fun signInToken(url: String): String? {
            val u = url.toHttpUrlOrNull() ?: return null
            if (!u.isHttps || u.host != "biz.gsb.gov.tr" || u.pathSegments.firstOrNull() != "edevlet") return null
            return u.queryParameter("token")?.takeIf { it.isNotBlank() }
        }

        /** The day as the official site sends it: midnight UTC of the chosen date. */
        internal fun wire(day: LocalDate): String = "${day}T00:00:00.000Z"

        /** A date from the service; one with an offset is read as the day it is in Turkey. */
        internal fun day(value: String?): LocalDate? {
            if (value == null) return null
            return try {
                OffsetDateTime.parse(value).atZoneSameInstant(TURKEY).toLocalDate()
            } catch (e: DateTimeParseException) {
                try {
                    LocalDateTime.parse(value).toLocalDate()
                } catch (e: DateTimeParseException) {
                    runCatching { LocalDate.parse(value.take(10)) }.getOrNull()
                }
            }
        }

        /** When a JWT says it expires, in epoch milliseconds; null for any other token. */
        internal fun expiry(token: String): Long? {
            val payload = token.split('.').takeIf { it.size == 3 }?.get(1) ?: return null
            val text = try {
                String(Base64.getUrlDecoder().decode(payload), Charsets.UTF_8)
            } catch (e: IllegalArgumentException) {
                return null
            }
            val seconds = (json(text)?.get("exp") as? JsonPrimitive)?.longOrNull ?: return null
            return runCatching { Instant.ofEpochSecond(seconds).toEpochMilli() }.getOrNull()
        }

        private fun json(text: String): JsonObject? = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null // SerializationException is an IllegalArgumentException
        }

        /** Text or number as text; null when missing, null or blank. */
        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null }

        private fun JsonObject.flag(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    }
}
