package com.example.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException

data class MailDomainDto(
    val id: String = "",
    val domain: String = "",
    val isActive: Boolean = true,
    val isPrivate: Boolean = false,
)

data class ProvisionedMailbox(
    val provider: String,
    val address: String,
    val password: String,
    val token: String,
    val accountId: String,
)

data class RemoteMailSummary(
    val id: String,
    val fromName: String,
    val fromAddress: String,
    val subject: String,
    val intro: String,
    val seen: Boolean,
    val isDeleted: Boolean,
    val createdAtRaw: String,
    val createdAtEpochMs: Long? = null,
    val inlineText: String? = null,
    val inlineHtml: String? = null,
)

data class RemoteMailDetail(
    val id: String,
    val text: String,
    val html: String,
)

sealed interface RemoteFetchResult<out T> {
    data class Ok<T>(val value: T) : RemoteFetchResult<T>
    data class Unauthorized(val message: String) : RemoteFetchResult<Nothing>
    data class Failure(val message: String) : RemoteFetchResult<Nothing>
}

/**
 * Hardened 5-provider keyless HTTPS temp mail service:
 *  1. mail.tm        (primary — Hydra REST, cached domains, Retry-After backoff, JWT refresh)
 *  2. mail.gw        (fallback 1 — Hydra REST compatible with mail.tm)
 *  3. tempfastmail   (fallback 2 — non-consuming REST, 48h lifespan)
 *  4. tempmail.lol   (fallback 3 — inline bodies cached locally in Room)
 *  5. maildrop       (fallback 4 — non-consuming GraphQL API, 24h lifespan)
 *
 * Includes per-provider cooldown gating, domain caching (10 min), tolerant JSON parsing
 * (hydra:member/member/data/arrays, @id fallback, object-or-string from, array-or-string html),
 * and clean Retry-After / transient error backoff to stop 429/timeout failures.
 */
class TempMailService(
    private val client: OkHttpClient,
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val mergePatchMediaType = "application/merge-patch+json; charset=utf-8".toMediaType()

    private val hydraProviders = linkedMapOf(
        PROVIDER_MAIL_TM to "https://api.mail.tm",
        PROVIDER_MAIL_GW to "https://api.mail.gw",
    )

    private data class CachedDomains(val domains: List<MailDomainDto>, val fetchedAtMs: Long)

    private val domainCache = ConcurrentHashMap<String, CachedDomains>()
    private val healthTracker = TempMailHealthTracker()
    private val lastAccountCreateAtMs = ConcurrentHashMap<String, Long>()

    fun getProviderHealthSnapshots(): List<ProviderHealthSnapshot> = healthTracker.snapshots()

    fun recordOtpDelivered(provider: String) {
        if (provider.isNotBlank()) healthTracker.recordOtpDelivered(provider)
    }

    fun fetchDomains(preferredProvider: String? = null): List<MailDomainDto> {
        val result = mutableListOf<MailDomainDto>()
        val hydraOrder = buildHydraOrder(preferredProvider)
        for (provider in hydraOrder) {
            if (isOnCooldown(provider)) continue
            val baseUrl = hydraProviders[provider] ?: continue
            val domains = runCatching { fetchHydraDomains(provider, baseUrl) }.getOrNull().orEmpty()
            domains.forEach { dto ->
                if (result.none { it.domain.equals(dto.domain, ignoreCase = true) }) {
                    result.add(dto)
                }
            }
        }
        // Always append reliable independent fallback domains as selectable options
        val extraOptions = listOf(
            MailDomainDto(id = PROVIDER_TEMP_FAST_MAIL, domain = DOMAIN_TEMP_FAST_MAIL, isActive = true),
            MailDomainDto(id = PROVIDER_TEMP_MAIL_LOL, domain = DOMAIN_TEMP_MAIL_LOL, isActive = true),
            MailDomainDto(id = PROVIDER_MAILDROP, domain = DOMAIN_MAILDROP, isActive = true),
        )
        extraOptions.forEach { opt ->
            if (result.none { it.domain.equals(opt.domain, ignoreCase = true) }) {
                result.add(opt)
            }
        }
        return result
    }

    fun provisionMailbox(
        username: String,
        password: String,
        preferredDomain: String? = null,
    ): Result<ProvisionedMailbox> {
        val baseOrder = buildProviderOrder(preferredDomain)
        val explicitPreferred = resolveExplicitProvider(preferredDomain)
        val attemptOrder = healthTracker.rankedProviders(baseOrder, explicitPreferred)
        val errors = mutableListOf<String>()

        for (provider in attemptOrder) {
            val startedMs = System.currentTimeMillis()
            val attempt = runCatching {
                when (provider) {
                    PROVIDER_MAIL_TM, PROVIDER_MAIL_GW -> {
                        val baseUrl = hydraProviders.getValue(provider)
                        provisionHydraMailbox(provider, baseUrl, username, password, preferredDomain)
                    }
                    PROVIDER_TEMP_FAST_MAIL -> provisionTempFastMail(password)
                    PROVIDER_TEMP_MAIL_LOL -> provisionTempMailLol(username, password)
                    PROVIDER_MAILDROP -> provisionMaildrop(username, password)
                    else -> throw IOException("Nhà cung cấp không được hỗ trợ")
                }
            }
            val elapsedMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
            if (attempt.isSuccess) {
                healthTracker.recordSuccess(provider, elapsedMs)
                return attempt
            } else {
                val err = attempt.exceptionOrNull()
                if (err is HttpStatusException && (err.code == 429 || err.code == 403)) {
                    healthTracker.recordRateLimit(provider, err.retryAfterMs)
                } else {
                    healthTracker.recordFailure(provider, elapsedMs, describeError(err))
                }
                errors.add("$provider: ${describeError(err)}")
            }
        }

        return Result.failure(
            IOException(errors.firstOrNull() ?: "Không kết nối được dịch vụ email tạm")
        )
    }

    fun refreshToken(provider: String, address: String, password: String): String? {
        val baseUrl = hydraProviders[provider] ?: return null
        if (isOnCooldown(provider)) return null
        val startedMs = System.currentTimeMillis()
        val result = runCatching {
            createHydraToken(provider, baseUrl, address, password).token
        }
        val elapsedMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
        return result.getOrNull()?.takeIf { it.isNotBlank() }?.also {
            healthTracker.recordSuccess(provider, elapsedMs)
        }
    }

    fun fetchMessages(provider: String, token: String): RemoteFetchResult<List<RemoteMailSummary>> {
        if (isLegacyProvider(provider)) {
            return RemoteFetchResult.Unauthorized("Nhà cung cấp cũ đã bị vô hiệu hóa")
        }
        if (isOnCooldown(provider) && provider in hydraProviders.keys) {
            val remainSec = healthTracker.cooldownRemainingSec(provider).coerceAtLeast(1L)
            return RemoteFetchResult.Failure("$provider đang giới hạn tốc độ (thử lại sau ${remainSec}s)")
        }
        val startedMs = System.currentTimeMillis()
        return try {
            val result = when (provider) {
                PROVIDER_MAIL_TM, PROVIDER_MAIL_GW -> {
                    val baseUrl = hydraProviders.getValue(provider)
                    fetchHydraMessages(provider, baseUrl, token)
                }
                PROVIDER_TEMP_FAST_MAIL -> RemoteFetchResult.Ok(fetchTempFastMailMessages(token))
                PROVIDER_TEMP_MAIL_LOL -> RemoteFetchResult.Ok(fetchTempMailLolMessages(token))
                PROVIDER_MAILDROP -> RemoteFetchResult.Ok(fetchMaildropMessages(token))
                else -> RemoteFetchResult.Unauthorized("Cần tạo hộp thư mới")
            }
            val elapsedMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
            when (result) {
                is RemoteFetchResult.Ok -> healthTracker.recordSuccess(provider, elapsedMs)
                is RemoteFetchResult.Failure -> healthTracker.recordFailure(provider, elapsedMs, result.message)
                is RemoteFetchResult.Unauthorized -> Unit
            }
            result
        } catch (e: HttpStatusException) {
            val elapsedMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
            when {
                e.code == 401 -> RemoteFetchResult.Unauthorized("Token hết hạn")
                e.code == 404 || e.code == 410 -> RemoteFetchResult.Unauthorized("Hộp thư đã hết hạn")
                e.code == 429 || e.code == 403 -> {
                    healthTracker.recordRateLimit(provider, e.retryAfterMs)
                    RemoteFetchResult.Failure("$provider bị giới hạn (HTTP ${e.code}) — đang tự giãn nhịp")
                }
                else -> {
                    healthTracker.recordFailure(provider, elapsedMs, e.detail.ifBlank { "HTTP ${e.code}" })
                    RemoteFetchResult.Failure("$provider: ${e.detail.ifBlank { "HTTP ${e.code}" }}")
                }
            }
        } catch (e: Exception) {
            val elapsedMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
            val desc = describeError(e)
            healthTracker.recordFailure(provider, elapsedMs, desc)
            RemoteFetchResult.Failure("$provider: $desc")
        }
    }

    fun fetchMessageDetail(provider: String, token: String, messageId: String): RemoteMailDetail? {
        if (isLegacyProvider(provider)) return null
        return runCatching {
            when (provider) {
                PROVIDER_MAIL_TM, PROVIDER_MAIL_GW -> {
                    val baseUrl = hydraProviders.getValue(provider)
                    fetchHydraDetail(provider, baseUrl, token, messageId)
                }
                PROVIDER_TEMP_FAST_MAIL -> fetchTempFastMailDetail(token, messageId)
                PROVIDER_MAILDROP -> fetchMaildropDetail(token, messageId)
                PROVIDER_TEMP_MAIL_LOL -> null // Delivered inline with fetchMessages()
                else -> null
            }
        }.getOrNull()
    }

    fun markMessageSeen(provider: String, token: String, messageId: String) {
        val baseUrl = hydraProviders[provider] ?: return
        runCatching {
            val body = JSONObject().put("seen", true).toString().toRequestBody(mergePatchMediaType)
            val req = Request.Builder()
                .url("$baseUrl/messages/$messageId")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .patch(body)
                .build()
            client.newCall(req).execute().close()
        }
    }

    fun deleteMessage(provider: String, token: String, messageId: String) {
        if (isLegacyProvider(provider)) return
        runCatching {
            when (provider) {
                PROVIDER_MAIL_TM, PROVIDER_MAIL_GW -> {
                    val baseUrl = hydraProviders[provider] ?: return
                    val req = Request.Builder()
                        .url("$baseUrl/messages/$messageId")
                        .header("Authorization", "Bearer $token")
                        .delete()
                        .build()
                    client.newCall(req).execute().close()
                }
                PROVIDER_MAILDROP -> {
                    val payload = JSONObject()
                        .put("query", "mutation DeleteMsg(\$mailbox: String!, \$id: String!) { delete(mailbox: \$mailbox, id: \$id) }")
                        .put(
                            "variables",
                            JSONObject()
                                .put("mailbox", token)
                                .put("id", messageId)
                        )
                        .toString()
                        .toRequestBody(jsonMediaType)
                    val req = Request.Builder()
                        .url(MAILDROP_GRAPHQL_URL)
                        .header("Accept", "application/json")
                        .post(payload)
                        .build()
                    client.newCall(req).execute().close()
                }
            }
        }
    }

    fun deleteAccount(provider: String, token: String, accountId: String) {
        val baseUrl = hydraProviders[provider] ?: return
        if (accountId.isBlank()) return
        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/accounts/$accountId")
                .header("Authorization", "Bearer $token")
                .delete()
                .build()
            client.newCall(req).execute().close()
        }
    }

    // ---------- 1 & 2. Hydra Providers (api.mail.tm / api.mail.gw) ----------

    private fun provisionHydraMailbox(
        provider: String,
        baseUrl: String,
        username: String,
        password: String,
        preferredDomain: String?,
    ): ProvisionedMailbox {
        // Respect gentle spacing between account creations to avoid triggering HTTP 429
        val lastCreate = lastAccountCreateAtMs[provider] ?: 0L
        val waitMs = MIN_CREATE_SPACING_MS - (System.currentTimeMillis() - lastCreate)
        if (waitMs > 0L) {
            runCatching { Thread.sleep(waitMs.coerceAtMost(2_000L)) }
        }

        val domains = fetchHydraDomains(provider, baseUrl)
        if (domains.isEmpty()) {
            throw IOException("Không có tên miền khả dụng")
        }
        val chosenDomain = domains.firstOrNull {
            !preferredDomain.isNullOrBlank() && it.domain.equals(preferredDomain, ignoreCase = true)
        }?.domain ?: domains.first().domain

        var candidateUser = username.lowercase().filter { it.isLetterOrDigit() || it == '.' || it == '_' }
            .ifEmpty { "user${(100000..999999).random()}" }

        var lastError: IOException? = null
        repeat(3) { attemptIdx ->
            val address = "$candidateUser@$chosenDomain"
            val payload = JSONObject()
                .put("address", address)
                .put("password", password)
                .toString()
                .toRequestBody(jsonMediaType)
            val req = Request.Builder()
                .url("$baseUrl/accounts")
                .header("Accept", "application/ld+json, application/json;q=0.9")
                .post(payload)
                .build()

            lastAccountCreateAtMs[provider] = System.currentTimeMillis()
            val response = executeWithTransientRetry(provider, req)
            response.use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val accountId = runCatching {
                        extractHydraId(JSONObject(bodyStr))
                    }.getOrDefault("")
                    val tokenResp = createHydraToken(provider, baseUrl, address, password)
                    if (tokenResp.token.isBlank()) {
                        throw IOException("Thiếu token xác thực")
                    }
                    return ProvisionedMailbox(
                        provider = provider,
                        address = address,
                        password = password,
                        token = tokenResp.token,
                        accountId = accountId.ifBlank { tokenResp.id },
                    )
                }

                val retryAfter = parseRetryAfterMs(resp.header("Retry-After"))
                val apiError = extractApiErrorMessage(bodyStr)
                if (resp.code == 422 && attemptIdx < 2) {
                    candidateUser = "${username.lowercase().take(12)}${(1000..9999).random()}"
                    lastError = HttpStatusException(422, apiError, retryAfter)
                } else {
                    throw HttpStatusException(resp.code, apiError, retryAfter)
                }
            }
        }
        throw lastError ?: IOException("Không tạo được tài khoản $provider")
    }

    private fun fetchHydraDomains(provider: String, baseUrl: String): List<MailDomainDto> {
        val cached = domainCache[provider]
        if (cached != null && (System.currentTimeMillis() - cached.fetchedAtMs) < DOMAIN_CACHE_TTL_MS) {
            return cached.domains
        }

        val req = Request.Builder()
            .url("$baseUrl/domains")
            .header("Accept", "application/ld+json, application/json;q=0.9")
            .get()
            .build()

        return executeWithTransientRetry(provider, req).use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw HttpStatusException(resp.code, extractApiErrorMessage(raw), parseRetryAfterMs(resp.header("Retry-After")))
            }
            val array = extractCollectionArray(raw)
            val result = mutableListOf<MailDomainDto>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val domain = obj.optString("domain").trim()
                val isActive = if (obj.has("isActive")) obj.optBoolean("isActive", true) else true
                val isPrivate = if (obj.has("isPrivate")) obj.optBoolean("isPrivate", false) else false
                if (domain.isNotEmpty() && isActive && !isPrivate) {
                    result.add(
                        MailDomainDto(
                            id = extractHydraId(obj),
                            domain = domain,
                            isActive = isActive,
                            isPrivate = isPrivate,
                        )
                    )
                }
            }
            if (result.isNotEmpty()) {
                domainCache[provider] = CachedDomains(result, System.currentTimeMillis())
            }
            result
        }
    }

    private data class HydraToken(val token: String, val id: String)

    private fun createHydraToken(
        provider: String,
        baseUrl: String,
        address: String,
        password: String,
    ): HydraToken {
        val payload = JSONObject()
            .put("address", address)
            .put("password", password)
            .toString()
            .toRequestBody(jsonMediaType)

        val req = Request.Builder()
            .url("$baseUrl/token")
            .header("Accept", "application/json")
            .post(payload)
            .build()

        return executeWithTransientRetry(provider, req).use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw HttpStatusException(resp.code, extractApiErrorMessage(raw), parseRetryAfterMs(resp.header("Retry-After")))
            }
            val json = JSONObject(raw)
            HydraToken(
                token = json.optString("token").trim(),
                id = extractHydraId(json),
            )
        }
    }

    private fun fetchHydraMessages(
        provider: String,
        baseUrl: String,
        token: String,
    ): RemoteFetchResult<List<RemoteMailSummary>> {
        val req = Request.Builder()
            .url("$baseUrl/messages")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/ld+json, application/json;q=0.9")
            .get()
            .build()

        return executeWithTransientRetry(provider, req).use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 401) {
                return@use RemoteFetchResult.Unauthorized("Token hết hạn")
            }
            if (resp.code == 429 || resp.code == 403) {
                val retryAfter = parseRetryAfterMs(resp.header("Retry-After"))
                applyCooldown(provider, retryAfter)
                return@use RemoteFetchResult.Failure("$provider bị giới hạn (HTTP ${resp.code}) — đang tự giãn nhịp")
            }
            if (!resp.isSuccessful) {
                val errMsg = extractApiErrorMessage(raw).ifBlank { "HTTP ${resp.code}" }
                return@use RemoteFetchResult.Failure("$provider: $errMsg")
            }
            val array = extractCollectionArray(raw)
            val list = mutableListOf<RemoteMailSummary>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = extractHydraId(obj)
                if (id.isEmpty()) continue
                val (fromName, fromAddress) = parseHydraFrom(obj.opt("from"))
                val createdRaw = obj.optString("createdAt").takeIf { it != "null" }.orEmpty()
                list.add(
                    RemoteMailSummary(
                        id = id,
                        fromName = fromName.ifBlank { fromAddress.ifBlank { "Người gửi ẩn danh" } },
                        fromAddress = fromAddress,
                        subject = obj.optString("subject").takeIf { it != "null" }.orEmpty(),
                        intro = obj.optString("intro").takeIf { it != "null" }.orEmpty(),
                        seen = obj.optBoolean("seen", false),
                        isDeleted = obj.optBoolean("isDeleted", false),
                        createdAtRaw = createdRaw,
                    )
                )
            }
            RemoteFetchResult.Ok(list)
        }
    }

    private fun fetchHydraDetail(
        provider: String,
        baseUrl: String,
        token: String,
        messageId: String,
    ): RemoteMailDetail? {
        val req = Request.Builder()
            .url("$baseUrl/messages/$messageId")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/ld+json, application/json;q=0.9")
            .get()
            .build()

        return executeWithTransientRetry(provider, req).use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 429 || resp.code == 403) {
                applyCooldown(provider, parseRetryAfterMs(resp.header("Retry-After")))
                return@use null
            }
            if (!resp.isSuccessful) return@use null
            val json = JSONObject(raw)
            val html = when (val htmlNode = json.opt("html")) {
                is JSONArray -> buildString {
                    for (i in 0 until htmlNode.length()) {
                        if (i > 0) append('\n')
                        append(htmlNode.optString(i))
                    }
                }
                is String -> htmlNode.takeIf { it != "null" }.orEmpty()
                else -> ""
            }
            val text = json.optString("text").takeIf { it != "null" }.orEmpty()
                .ifBlank { stripHtmlToText(html) }
            RemoteMailDetail(id = messageId, text = text, html = html)
        }
    }

    // ---------- 3. Temp Fast Mail (https://tempfastmail.com) ----------

    private fun provisionTempFastMail(password: String): ProvisionedMailbox {
        val req = Request.Builder()
            .url("$TEMP_FAST_MAIL_BASE/api/email-box")
            .header("Accept", "application/json")
            .post("{}".toRequestBody(jsonMediaType))
            .build()

        return client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw HttpStatusException(resp.code, extractApiErrorMessage(raw))
            val json = JSONObject(raw)
            val email = json.optString("email").trim()
            val uuid = json.optString("uuid").trim()
            if (email.isEmpty() || uuid.isEmpty()) {
                throw IOException("Phản hồi thiếu email/uuid")
            }
            ProvisionedMailbox(
                provider = PROVIDER_TEMP_FAST_MAIL,
                address = email,
                password = password,
                token = uuid,
                accountId = uuid,
            )
        }
    }

    private fun fetchTempFastMailMessages(uuid: String): List<RemoteMailSummary> {
        val req = Request.Builder()
            .url("$TEMP_FAST_MAIL_BASE/api/email-box/$uuid/emails")
            .header("Accept", "application/json")
            .get()
            .build()

        return client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw HttpStatusException(resp.code, extractApiErrorMessage(raw))
            val trimmed = raw.trim()
            val array = when {
                trimmed.isEmpty() -> JSONArray()
                trimmed.startsWith("[") -> JSONArray(trimmed)
                else -> JSONObject(trimmed).let {
                    it.optJSONArray("emails") ?: it.optJSONArray("data") ?: JSONArray()
                }
            }
            val list = mutableListOf<RemoteMailSummary>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("uuid").trim()
                if (id.isEmpty()) continue
                val fromAddr = obj.optString("from").trim()
                val fromName = obj.optString("from_name").takeIf {
                    it.isNotBlank() && it != "null"
                } ?: fromAddr.ifBlank { "Người gửi ẩn danh" }
                list.add(
                    RemoteMailSummary(
                        id = id,
                        fromName = fromName,
                        fromAddress = fromAddr,
                        subject = obj.optString("subject").trim(),
                        intro = "",
                        seen = false,
                        isDeleted = false,
                        createdAtRaw = obj.optString("received_at"),
                    )
                )
            }
            list
        }
    }

    private fun fetchTempFastMailDetail(uuid: String, emailUuid: String): RemoteMailDetail? {
        val req = Request.Builder()
            .url("$TEMP_FAST_MAIL_BASE/api/email-box/$uuid/email/$emailUuid")
            .header("Accept", "application/json")
            .get()
            .build()

        return client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return@use null
            val json = JSONObject(raw)
            val html = json.optString("html").takeIf { it != "null" }.orEmpty()
            val text = json.optString("text").takeIf { it != "null" }.orEmpty()
                .ifBlank { stripHtmlToText(html) }
            RemoteMailDetail(id = emailUuid, text = text, html = html)
        }
    }

    // ---------- 4. TempMail.lol v2 (https://api.tempmail.lol/v2) ----------

    private fun provisionTempMailLol(username: String, password: String): ProvisionedMailbox {
        val cleanPrefix = username.lowercase().filter { it.isLetterOrDigit() }.take(18)
        val firstAttempt = runCatching {
            requestTempMailLolCreate(JSONObject().put("prefix", cleanPrefix))
        }
        if (firstAttempt.isSuccess) {
            return firstAttempt.getOrThrow().copy(password = password)
        }
        return requestTempMailLolCreate(JSONObject()).copy(password = password)
    }

    private fun requestTempMailLolCreate(bodyJson: JSONObject): ProvisionedMailbox {
        val req = Request.Builder()
            .url("$TEMP_MAIL_LOL_BASE/inbox/create")
            .header("Accept", "application/json")
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        return client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw HttpStatusException(resp.code, extractApiErrorMessage(raw))
            val json = JSONObject(raw)
            val address = json.optString("address").trim()
            val token = json.optString("token").trim()
            if (address.isEmpty() || token.isEmpty()) {
                throw IOException("Phản hồi thiếu address/token")
            }
            ProvisionedMailbox(
                provider = PROVIDER_TEMP_MAIL_LOL,
                address = address,
                password = "",
                token = token,
                accountId = token,
            )
        }
    }

    private fun fetchTempMailLolMessages(token: String): List<RemoteMailSummary> {
        val url = "$TEMP_MAIL_LOL_BASE/inbox".toHttpUrl().newBuilder()
            .addQueryParameter("token", token)
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()

        return client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw HttpStatusException(resp.code, extractApiErrorMessage(raw))
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed == "null") throw HttpStatusException(404)
            val json = JSONObject(trimmed)
            if (json.optBoolean("expired", false)) throw HttpStatusException(410)
            val arr = json.optJSONArray("emails") ?: JSONArray()
            val list = mutableListOf<RemoteMailSummary>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val fromAddr = obj.optString("from").trim()
                val subject = obj.optString("subject").trim()
                val body = obj.optString("body").takeIf { it != "null" }.orEmpty()
                val html = obj.optString("html").takeIf { it != "null" }.orEmpty()
                val dateVal = obj.optLong("date", 0L)
                val epochMs = when {
                    dateVal > 1_000_000_000_000L -> dateVal
                    dateVal > 1_000_000_000L -> dateVal * 1000L
                    else -> System.currentTimeMillis()
                }
                val syntheticId = stableMessageId("tml|$dateVal|$fromAddr|$subject|${body.take(64)}")
                val plainText = body.ifBlank { stripHtmlToText(html) }
                list.add(
                    RemoteMailSummary(
                        id = syntheticId,
                        fromName = fromAddr.ifBlank { "Người gửi ẩn danh" },
                        fromAddress = fromAddr,
                        subject = subject,
                        intro = plainText.take(140),
                        seen = false,
                        isDeleted = false,
                        createdAtRaw = "",
                        createdAtEpochMs = epochMs,
                        inlineText = plainText,
                        inlineHtml = html,
                    )
                )
            }
            list
        }
    }

    // ---------- 5. Maildrop GraphQL (https://api.maildrop.cc/graphql) ----------

    private fun provisionMaildrop(username: String, password: String): ProvisionedMailbox {
        val mailbox = username.lowercase().filter { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }.take(24)
            .ifEmpty { "vault${(100000..999999).random()}" }
        fetchMaildropMessages(mailbox)
        return ProvisionedMailbox(
            provider = PROVIDER_MAILDROP,
            address = "$mailbox@$DOMAIN_MAILDROP",
            password = password,
            token = mailbox,
            accountId = mailbox,
        )
    }

    private fun fetchMaildropMessages(mailbox: String): List<RemoteMailSummary> {
        val payload = JSONObject()
            .put("query", "query Inbox(\$mailbox: String!) { inbox(mailbox: \$mailbox) { id headerfrom subject date } }")
            .put("variables", JSONObject().put("mailbox", mailbox))
            .toString()
            .toRequestBody(jsonMediaType)
        val req = Request.Builder()
            .url(MAILDROP_GRAPHQL_URL)
            .header("Accept", "application/json")
            .post(payload)
            .build()

        return client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw HttpStatusException(resp.code, extractApiErrorMessage(raw))
            val data = JSONObject(raw).optJSONObject("data") ?: throw IOException("Thiếu dữ liệu Maildrop")
            val arr = data.optJSONArray("inbox") ?: JSONArray()
            val list = mutableListOf<RemoteMailSummary>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                if (id.isEmpty()) continue
                val headerFrom = obj.optString("headerfrom").trim()
                list.add(
                    RemoteMailSummary(
                        id = id,
                        fromName = headerFrom.ifBlank { "Người gửi ẩn danh" },
                        fromAddress = extractEmailAddress(headerFrom),
                        subject = obj.optString("subject").trim(),
                        intro = "",
                        seen = false,
                        isDeleted = false,
                        createdAtRaw = obj.optString("date"),
                    )
                )
            }
            list
        }
    }

    private fun fetchMaildropDetail(mailbox: String, messageId: String): RemoteMailDetail? {
        val payload = JSONObject()
            .put("query", "query Msg(\$mailbox: String!, \$id: String!) { message(mailbox: \$mailbox, id: \$id) { id subject headerfrom date html data } }")
            .put(
                "variables",
                JSONObject()
                    .put("mailbox", mailbox)
                    .put("id", messageId)
            )
            .toString()
            .toRequestBody(jsonMediaType)
        val req = Request.Builder()
            .url(MAILDROP_GRAPHQL_URL)
            .header("Accept", "application/json")
            .post(payload)
            .build()

        return client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return@use null
            val msg = JSONObject(raw).optJSONObject("data")?.optJSONObject("message") ?: return@use null
            val htmlRaw = msg.optString("html").takeIf { it != "null" }.orEmpty()
            val rawData = msg.optString("data").takeIf { it != "null" }.orEmpty()
            val looksHtml = htmlRaw.contains("<") && htmlRaw.contains(">")
            val plainText = if (looksHtml) stripHtmlToText(htmlRaw) else htmlRaw.ifBlank { rawData }
            RemoteMailDetail(id = messageId, text = plainText, html = if (looksHtml) htmlRaw else "")
        }
    }

    // ---------- Reliability & Parsing Helpers ----------

    private fun executeWithTransientRetry(provider: String, req: Request): okhttp3.Response {
        var lastIo: IOException? = null
        repeat(2) { attempt ->
            try {
                val resp = client.newCall(req).execute()
                if (resp.code in listOf(502, 503, 504) && attempt == 0) {
                    resp.close()
                    Thread.sleep(750L)
                } else {
                    return resp
                }
            } catch (e: SocketTimeoutException) {
                lastIo = e
                if (attempt == 0) runCatching { Thread.sleep(500L) }
            } catch (e: IOException) {
                lastIo = e
                if (attempt == 0) runCatching { Thread.sleep(400L) } else throw e
            }
        }
        throw lastIo ?: IOException("Lỗi kết nối $provider")
    }

    private fun isOnCooldown(provider: String): Boolean = healthTracker.isOnCooldown(provider)

    private fun applyCooldown(provider: String, retryAfterMs: Long?) {
        healthTracker.recordRateLimit(provider, retryAfterMs)
    }

    private fun resolveExplicitProvider(preferredDomain: String?): String? {
        val cleaned = preferredDomain?.trim()?.lowercase() ?: return null
        return when (cleaned) {
            DOMAIN_TEMP_FAST_MAIL, PROVIDER_TEMP_FAST_MAIL -> PROVIDER_TEMP_FAST_MAIL
            DOMAIN_TEMP_MAIL_LOL, PROVIDER_TEMP_MAIL_LOL -> PROVIDER_TEMP_MAIL_LOL
            DOMAIN_MAILDROP, PROVIDER_MAILDROP -> PROVIDER_MAILDROP
            PROVIDER_MAIL_TM -> PROVIDER_MAIL_TM
            PROVIDER_MAIL_GW -> PROVIDER_MAIL_GW
            else -> domainCache.entries.firstOrNull { (_, entry) ->
                entry.domains.any { it.domain.equals(cleaned, ignoreCase = true) }
            }?.key
        }
    }

    private fun parseRetryAfterMs(header: String?): Long? {
        val secs = header?.trim()?.toLongOrNull() ?: return null
        return (secs * 1_000L).coerceIn(5_000L, 60_000L)
    }

    private fun extractHydraId(obj: JSONObject): String {
        val direct = obj.optString("id").trim()
        if (direct.isNotEmpty() && direct != "null") return direct
        val atId = obj.optString("@id").trim()
        if (atId.isNotEmpty() && atId != "null") return atId.substringAfterLast('/')
        return ""
    }

    private fun parseHydraFrom(fromNode: Any?): Pair<String, String> {
        return when (fromNode) {
            is JSONObject -> {
                val addr = fromNode.optString("address").takeIf { it != "null" }.orEmpty().trim()
                val name = fromNode.optString("name").takeIf { it != "null" }.orEmpty().trim()
                name.ifBlank { addr } to addr
            }
            is String -> {
                val trimmed = fromNode.trim()
                trimmed to extractEmailAddress(trimmed)
            }
            else -> "" to ""
        }
    }

    private fun extractCollectionArray(raw: String): JSONArray {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return JSONArray()
        if (trimmed.startsWith("[")) return JSONArray(trimmed)
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return JSONArray()
        return obj.optJSONArray("hydra:member")
            ?: obj.optJSONArray("member")
            ?: obj.optJSONArray("items")
            ?: obj.optJSONArray("data")
            ?: JSONArray()
    }

    private fun extractApiErrorMessage(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return ""
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return ""
        val direct = obj.optString("hydra:description")
            .ifBlank { obj.optString("detail") }
            .ifBlank { obj.optString("message") }
            .ifBlank { obj.optString("error") }
        if (direct.isNotBlank() && direct != "null") return direct.take(70)
        val violations = obj.optJSONArray("violations")
        if (violations != null && violations.length() > 0) {
            val v = violations.optJSONObject(0)?.optString("message").orEmpty()
            if (v.isNotBlank()) return v.take(70)
        }
        return ""
    }

    private fun buildHydraOrder(preferredProvider: String?): List<String> {
        val base = listOf(PROVIDER_MAIL_TM, PROVIDER_MAIL_GW)
        return if (preferredProvider != null && preferredProvider in base) {
            listOf(preferredProvider) + base.filter { it != preferredProvider }
        } else {
            base
        }
    }

    private fun buildProviderOrder(preferredDomain: String?): List<String> {
        val all = listOf(
            PROVIDER_MAIL_TM,
            PROVIDER_MAIL_GW,
            PROVIDER_TEMP_FAST_MAIL,
            PROVIDER_TEMP_MAIL_LOL,
            PROVIDER_MAILDROP,
        )
        val cleaned = preferredDomain?.trim()?.lowercase() ?: return all
        val preferredProvider = when (cleaned) {
            DOMAIN_TEMP_FAST_MAIL, PROVIDER_TEMP_FAST_MAIL -> PROVIDER_TEMP_FAST_MAIL
            DOMAIN_TEMP_MAIL_LOL, PROVIDER_TEMP_MAIL_LOL -> PROVIDER_TEMP_MAIL_LOL
            DOMAIN_MAILDROP, PROVIDER_MAILDROP -> PROVIDER_MAILDROP
            PROVIDER_MAIL_TM -> PROVIDER_MAIL_TM
            PROVIDER_MAIL_GW -> PROVIDER_MAIL_GW
            else -> {
                // Match cached mail.tm / mail.gw domain directly so user choice is honored
                val matched = domainCache.entries.firstOrNull { (_, entry) ->
                    entry.domains.any { it.domain.equals(cleaned, ignoreCase = true) }
                }?.key
                matched
            }
        }
        return if (preferredProvider != null) {
            listOf(preferredProvider) + all.filter { it != preferredProvider }
        } else {
            all
        }
    }

    private fun stripHtmlToText(html: String): String {
        if (html.isBlank()) return ""
        return html
            .replace(Regex("<style[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<script[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<[^>]*>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun extractEmailAddress(headerFrom: String): String {
        val match = Regex("<([^>]+)>").find(headerFrom)
        return match?.groupValues?.getOrNull(1)?.trim().takeUnless { it.isNullOrBlank() } ?: headerFrom
    }

    private fun stableMessageId(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun describeError(error: Throwable?): String {
        return when (error) {
            is UnknownHostException -> "Không phân giải DNS"
            is SocketTimeoutException -> "Hết thời gian chờ"
            is SSLException -> "Lỗi SSL"
            is HttpStatusException -> error.detail.ifBlank { "HTTP ${error.code}" }
            is IOException -> error.message?.take(60) ?: "Lỗi mạng"
            else -> error?.message?.take(60) ?: "Lỗi không xác định"
        }
    }

    private class HttpStatusException(
        val code: Int,
        val detail: String = "",
        val retryAfterMs: Long? = null,
    ) : IOException(detail.ifBlank { "HTTP $code" })

    companion object {
        const val PROVIDER_MAIL_TM = "mail.tm"
        const val PROVIDER_MAIL_GW = "mail.gw"
        const val PROVIDER_TEMP_FAST_MAIL = "tempfastmail"
        const val PROVIDER_TEMP_MAIL_LOL = "tempmail.lol"
        const val PROVIDER_MAILDROP = "maildrop"

        const val DOMAIN_TEMP_FAST_MAIL = "tempfastmail.com"
        const val DOMAIN_TEMP_MAIL_LOL = "tempmail.lol"
        const val DOMAIN_MAILDROP = "maildrop.cc"

        private const val TEMP_FAST_MAIL_BASE = "https://tempfastmail.com"
        private const val TEMP_MAIL_LOL_BASE = "https://api.tempmail.lol/v2"
        private const val MAILDROP_GRAPHQL_URL = "https://api.maildrop.cc/graphql"

        private const val DOMAIN_CACHE_TTL_MS = 10 * 60_000L
        private const val DEFAULT_RATE_LIMIT_COOLDOWN_MS = 20_000L
        private const val MIN_CREATE_SPACING_MS = 1_200L

        private val LEGACY_BLOCKED_PROVIDERS = setOf("guerrillamail")

        fun isLegacyProvider(provider: String?): Boolean {
            val normalized = provider?.trim()?.lowercase().orEmpty()
            return normalized.isEmpty() || normalized in LEGACY_BLOCKED_PROVIDERS
        }
    }
}
