package com.ritesh.cashiro.data.ingestion

import android.util.Base64
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ritesh.cashiro.data.manager.SmsTransactionProcessor
import com.ritesh.parser.core.BankEmailAlertParser
import com.ritesh.parser.core.ParsedTransaction
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight Gmail REST API client (zero JavaMail/IMAP APK bloat) that fetches official
 * bank email alerts using a user-provided OAuth 2.0 Bearer token with `gmail.readonly`
 * scope, parses them via [BankEmailAlertParser] (`EMAIL_STATEMENT` trust tier), and
 * feeds them through [SmsTransactionProcessor] for UTR deduplication & gap filling.
 */
@Singleton
class GmailAlertSyncClient @Inject constructor(
    private val smsTransactionProcessor: SmsTransactionProcessor
) {
    private val httpClient = HttpClient(Android)

    companion object {
        private const val GMAIL_BASE = "https://gmail.googleapis.com/gmail/v1/users/me/messages"
        private const val DEFAULT_QUERY =
            "(debited OR credited OR transaction OR \"credit card\" OR UPI OR NEFT OR IMPS) newer_than:30d"
    }

    data class SyncSummary(
        val fetched: Int,
        val parsed: Int,
        val savedOrMerged: Int,
        val error: String? = null
    )

    suspend fun syncBankAlerts(
        oauthAccessToken: String,
        query: String = DEFAULT_QUERY,
        maxMessages: Int = 50
    ): SyncSummary {
        return try {
            val listResponse = httpClient.get(GMAIL_BASE) {
                header(HttpHeaders.Authorization, "Bearer $oauthAccessToken")
                parameter("q", query)
                parameter("maxResults", maxMessages.coerceIn(1, 100))
            }
            if (!listResponse.status.isSuccess()) {
                return SyncSummary(0, 0, 0, error = "Gmail API HTTP ${listResponse.status.value}")
            }

            val root = JsonParser.parseString(listResponse.bodyAsText()).asJsonObject
            val messages = root.getAsJsonArray("messages") ?: return SyncSummary(0, 0, 0)

            var parsedCount = 0
            var savedCount = 0
            val scanCache = smsTransactionProcessor.createScanCache()

            for (element in messages) {
                val id = element.asJsonObject.get("id")?.asString ?: continue
                val msgResponse = httpClient.get("$GMAIL_BASE/$id") {
                    header(HttpHeaders.Authorization, "Bearer $oauthAccessToken")
                    parameter("format", "full")
                }
                if (!msgResponse.status.isSuccess()) continue

                val msgJson = JsonParser.parseString(msgResponse.bodyAsText()).asJsonObject
                val parsed = parseGmailMessage(msgJson) ?: continue
                parsedCount++

                val result = smsTransactionProcessor.saveParsedTransaction(
                    parsedTransaction = parsed,
                    smsBody = parsed.smsBody,
                    scanCache = scanCache
                )
                if (result.success) savedCount++
            }

            SyncSummary(
                fetched = messages.size(),
                parsed = parsedCount,
                savedOrMerged = savedCount
            )
        } catch (e: Exception) {
            SyncSummary(0, 0, 0, error = e.message ?: "Gmail sync failed")
        }
    }

    private fun parseGmailMessage(msgJson: JsonObject): ParsedTransaction? {
        val timestamp = msgJson.get("internalDate")?.asString?.toLongOrNull() ?: System.currentTimeMillis()
        val payload = msgJson.getAsJsonObject("payload") ?: return null
        val headers = payload.getAsJsonArray("headers") ?: return null

        var from = ""
        var subject = ""
        for (h in headers) {
            val obj = h.asJsonObject
            when (obj.get("name")?.asString?.lowercase()) {
                "from" -> from = obj.get("value")?.asString.orEmpty()
                "subject" -> subject = obj.get("value")?.asString.orEmpty()
            }
        }
        val body = extractBestBody(payload) ?: return null
        return BankEmailAlertParser.parseEmail(
            fromAddress = from,
            subject = subject,
            rawBody = body,
            timestamp = timestamp
        )
    }

    private fun extractBestBody(payload: JsonObject): String? {
        payload.getAsJsonObject("body")?.get("data")?.asString?.let { data ->
            if (data.isNotBlank()) return decodeBase64Url(data)
        }
        val parts = payload.getAsJsonArray("parts") ?: return null
        var htmlFallback: String? = null
        for (part in parts) {
            val obj = part.asJsonObject
            val mimeType = obj.get("mimeType")?.asString.orEmpty().lowercase()
            val data = obj.getAsJsonObject("body")?.get("data")?.asString
            if (!data.isNullOrBlank()) {
                if (mimeType == "text/plain") return decodeBase64Url(data)
                if (mimeType == "text/html" && htmlFallback == null) htmlFallback = decodeBase64Url(data)
            }
            if (obj.has("parts")) {
                extractBestBody(obj)?.let { return it }
            }
        }
        return htmlFallback
    }

    private fun decodeBase64Url(data: String): String {
        val bytes = Base64.decode(data, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        return String(bytes, Charsets.UTF_8)
    }
}
