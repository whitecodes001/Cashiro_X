package com.ritesh.cashiro.data.ingestion

import com.ritesh.parser.core.ParsedTransaction
import com.ritesh.parser.core.SlotExtractorFallback
import com.ritesh.parser.core.TransactionSource
import com.ritesh.parser.core.TransactionType
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Generic Indian bank statement CSV parser producing highest-trust
 * [TransactionSource.EMAIL_STATEMENT] transactions for UTR enrichment and gap filling.
 */
object BankStatementCsvParser {

    private val dateFormats = listOf(
        DateTimeFormatter.ofPattern("dd/MM/yyyy"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy"),
        DateTimeFormatter.ofPattern("dd MMM yyyy"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd"),
        DateTimeFormatter.ofPattern("dd/MM/yy"),
        DateTimeFormatter.ofPattern("dd-MM-yy")
    )

    private val amountRegex = Regex("""[^\d.]""")

    fun parseCsv(
        csvContent: String,
        bankName: String,
        accountLast4: String? = null,
        isCreditCard: Boolean = false
    ): List<ParsedTransaction> {
        val lines = csvContent.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.size < 2) return emptyList()

        val headerIndex = lines.indexOfFirst { line ->
            val lower = line.lowercase()
            lower.contains("date") && (lower.contains("debit") || lower.contains("amount") || lower.contains("withdrawal"))
        }
        if (headerIndex == -1 || headerIndex + 1 >= lines.size) return emptyList()

        val headers = splitCsvLine(lines[headerIndex]).map { it.trim().lowercase() }
        val dateCol = headers.indexOfFirst { it.contains("date") }
        val descCol = headers.indexOfFirst { it.contains("narration") || it.contains("description") || it.contains("particular") || it.contains("remarks") }
        val refCol = headers.indexOfFirst { it.contains("ref") || it.contains("utr") || it.contains("chq") || it.contains("cheque") }
        val debitCol = headers.indexOfFirst { it.contains("debit") || it.contains("withdrawal") || it == "dr" }
        val creditCol = headers.indexOfFirst { it.contains("credit") || it.contains("deposit") || it == "cr" }
        val amountCol = headers.indexOfFirst { it == "amount" || it.contains("txn amount") }
        val balanceCol = headers.indexOfFirst { it.contains("balance") }

        if (dateCol == -1 || descCol == -1) return emptyList()

        val results = mutableListOf<ParsedTransaction>()
        for (i in (headerIndex + 1) until lines.size) {
            val cols = splitCsvLine(lines[i])
            if (cols.size <= maxOf(dateCol, descCol)) continue

            val timestamp = parseDateMillis(cols[dateCol].trim()) ?: continue
            val description = cols[descCol].trim()
            if (description.isBlank()) continue

            val debit = debitCol.takeIf { it in cols.indices }?.let { parseAmount(cols[it]) }
            val credit = creditCol.takeIf { it in cols.indices }?.let { parseAmount(cols[it]) }
            val balance = balanceCol.takeIf { it in cols.indices }?.let { parseAmount(cols[it]) }
            val refFromCol = refCol.takeIf { it in cols.indices }?.get(cols)
                ?.trim()
                ?.takeIf { it.isNotBlank() && it != "-" }

            val (amount, type) = when {
                debit != null && debit > BigDecimal.ZERO -> debit to (if (isCreditCard) TransactionType.CREDIT else TransactionType.EXPENSE)
                credit != null && credit > BigDecimal.ZERO -> credit to TransactionType.INCOME
                amountCol in cols.indices -> {
                    val amt = parseAmount(cols[amountCol]) ?: continue
                    if (amt <= BigDecimal.ZERO) continue
                    val dir = SlotExtractorFallback.classifyDirectionStrict(description) ?: TransactionType.EXPENSE
                    val finalDir = if (isCreditCard && dir == TransactionType.EXPENSE) TransactionType.CREDIT else dir
                    amt to finalDir
                }
                else -> continue
            }

            val slots = SlotExtractorFallback.extract(description)
            val utr = refFromCol?.filter { it.isDigit() }?.takeIf { it.length == 12 } ?: slots.utrReference ?: refFromCol

            results.add(
                ParsedTransaction(
                    amount = amount,
                    type = type,
                    merchant = slots.merchant ?: description.take(60),
                    reference = utr,
                    accountLast4 = accountLast4 ?: slots.accountLast4,
                    balance = balance,
                    smsBody = "STATEMENT: $description",
                    sender = "STATEMENT:$bankName",
                    timestamp = timestamp,
                    bankName = bankName,
                    isFromCard = isCreditCard,
                    currency = "INR",
                    sourceType = TransactionSource.EMAIL_STATEMENT,
                    confidence = 0.98f,
                    vpa = slots.vpa,
                    isPspGateway = false
                )
            )
        }
        return results
    }

    private fun Int.get(list: List<String>): String = list[this]

    private fun parseAmount(raw: String): BigDecimal? {
        val cleaned = raw.trim().replace(",", "").replace(amountRegex, "")
        if (cleaned.isBlank()) return null
        return cleaned.toBigDecimalOrNull()?.abs()
    }

    private fun parseDateMillis(raw: String): Long? {
        val clean = raw.substringBefore(" ").trim()
        for (fmt in dateFormats) {
            runCatching {
                return LocalDate.parse(clean, fmt)
                    .atStartOfDay(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            }
        }
        return null
    }

    private fun splitCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    result.add(current.toString())
                    current.clear()
                }
                else -> current.append(ch)
            }
        }
        result.add(current.toString())
        return result
    }
}
