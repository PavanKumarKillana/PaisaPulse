package com.roastspend.app.domain.parser

import java.math.BigDecimal

enum class TransactionSource {
    NOTIFICATION,
    WIDGET_PRESET,
    QUICK_ADD
}

enum class TransactionType {
    DEBIT,
    CREDIT,
    UNKNOWN
}

enum class TransactionStatus {
    NORMAL,
    REFUND,
    REVERSED
}

data class ParsedTransaction(
    val amountPaise: Long,
    val merchantRaw: String,
    val utr: String?,
    val spentAtMs: Long,
    val source: TransactionSource = TransactionSource.NOTIFICATION,
    val transactionStatus: TransactionStatus = TransactionStatus.NORMAL,
    val transactionType: TransactionType = TransactionType.UNKNOWN
)

object NotificationParser {

    private val DEBIT_SIGNAL_REGEX = Regex(
        """(?i)\b(?:paid|sent|debited|spent|transferred|payment\s+of|deducted|withdrawn)\b"""
    )

    private val USER_ACCOUNT_DEBIT_REGEX = Regex(
        """(?i)\b(?:debited|deducted|withdrawn|spent)\b"""
    )

    private val PAYMENT_CONTEXT_REGEX = Regex(
        """(?i)\b(?:upi|payment|account|a/c|acct|to|from|via|merchant|ref(?:erence)?|utr|txn)\b"""
    )

    private val HARD_REJECT_REGEX = Regex(
        """(?i)\b(?:credited\s+(?:to|in|into|with|by)|has\s+been\s+credited|is\s+credited|received\s+(?:from|in|rs\.?|inr|₹|[0-9])|payment\s+(?:of\s+(?:rs\.?|inr|₹)?\s*[0-9.,]+\s+)?received|sent\s+you|paid\s+you|transferred\s+to\s+(?:your|a/c|acct|account)|added\s+to\s+(?:your|a/c|acct|account)|otp|one\s+time\s+password|verification\s+code|requesting|collect\s+request|mandate|failed|declined|unsuccessful)\b"""
    )

    private val PROMO_REJECT_REGEX = Regex(
        """(?i)\b(?:cashback|refund)\b"""
    )

    private val AMOUNT_REGEX = Regex(
        """(?i)(?:\b(?:rs\.?|inr)|₹|debited\s+by)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    )

    private val UTR_REGEX = Regex(
        """(?i)(?:\b(?:utr|upi\s*ref(?:\s*no)?|ref(?:\s*no)?|txn\s*id)[:\s#-]*([0-9]{12}|[a-z0-9]{10,22})\b|\bupi[:\s#-]+([0-9]{12})\b)"""
    )

    private val MERCHANT_PATTERNS = listOf(
        // Pattern A: UPI apps ("Paid ₹120.00 to Sri Sai Bakery via PhonePe", "You paid ₹45 to Ramesh Tea Stall")
        Regex("""(?i)(?:paid|sent|transferred)\s+(?:(?:rs\.?|inr|₹)\s*)?[0-9][0-9,]*(?:\.[0-9]{1,2})?\s+to\s+([a-z0-9 @&._'-]{2,40}?)(?=\s+(?:via|on|using|from|ref|utr|upi|at)\b|[.,]|$)"""),
        // Pattern B: HDFC ("From HDFC Bank A/C *1234 To Tea Point On ...")
        Regex("""(?i)\bfrom\s+.{3,40}?\s+to\s+([a-z0-9 @&._'-]{2,40}?)(?=\s+(?:on|ref|utr|upi|at)\b|[.,]|$)"""),
        // Pattern C: SBI ("trf to Zomato Refno ...")
        Regex("""(?i)\btrf\s+to\s+([a-z0-9 @&._'-]{2,40}?)(?=\s+(?:refno|ref|on|utr|upi)\b|[.,]|$)"""),
        // Pattern D: ICICI / Axis ("; Uber India credited.")
        Regex("""(?i);\s*([a-z0-9 @&._'-]{2,40}?)\s+credited(?=\s*[.,;]|$)""")
    )

    // Matches 10-digit Indian mobile numbers (optionally prefixed with 91) inside a VPA like 9876543210@ybl
    private val VPA_PHONE_REGEX = Regex("""(?i)\b(?:91)?([6-9][0-9]{5})([0-9]{4})(@[a-z0-9._-]+)\b""")

    fun parse(
        packageName: String,
        title: String?,
        text: String?,
        bigText: String?,
        postTimeMs: Long
    ): ParsedTransaction? {
        val combined = listOfNotNull(title, text, bigText)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("\n")

        return parseDebitBody(combined, postTimeMs)
    }

    fun parseSmsDebit(
        sender: String?,
        body: String,
        timestampMs: Long
    ): ParsedTransaction? {
        val combined = listOfNotNull(sender?.trim(), body.trim())
            .filter { it.isNotEmpty() }
            .joinToString("\n")
        return parseDebitBody(combined, timestampMs)
    }

    private fun parseDebitBody(combined: String, timestampMs: Long): ParsedTransaction? {
        if (combined.isBlank()) return null
        if (HARD_REJECT_REGEX.containsMatchIn(combined)) return null

        val hasDebitSignal = DEBIT_SIGNAL_REGEX.containsMatchIn(combined)
        if (!hasDebitSignal) {
            if (PROMO_REJECT_REGEX.containsMatchIn(combined)) return null
            return null
        }
        // Bare conversational phrases such as "paid Rs 100" are ambiguous. Require a
        // recipient, account, payment rail, or reference unless the user's account is
        // explicitly described as debited/deducted/withdrawn/spent.
        if (!USER_ACCOUNT_DEBIT_REGEX.containsMatchIn(combined) && !PAYMENT_CONTEXT_REGEX.containsMatchIn(combined)) {
            return null
        }

        val amountMatch = AMOUNT_REGEX.find(combined) ?: return null
        val amountClean = amountMatch.groupValues[1].replace(",", "")
        val amountPaise = runCatching {
            BigDecimal(amountClean).multiply(BigDecimal(100)).longValueExact()
        }.getOrNull() ?: return null

        if (amountPaise <= 0L) return null

        val rawMerchant = MERCHANT_PATTERNS
            .firstNotNullOfOrNull { pattern ->
                pattern.find(combined)?.groupValues?.getOrNull(1)?.trim()
            }
            ?.takeIf { it.isNotBlank() }
            ?: "UPI Spend"

        val maskedMerchant = maskSensitiveMerchant(rawMerchant)

        return ParsedTransaction(
            amountPaise = amountPaise,
            merchantRaw = maskedMerchant,
            utr = extractUtr(combined),
            spentAtMs = timestampMs,
            source = TransactionSource.NOTIFICATION,
            transactionStatus = TransactionStatus.NORMAL,
            transactionType = TransactionType.DEBIT
        )
    }

    fun maskSensitiveMerchant(merchant: String): String {
        return VPA_PHONE_REGEX.replace(merchant.trim()) { match ->
            val lastFour = match.groupValues[2]
            val handle = match.groupValues[3]
            "******$lastFour$handle"
        }
    }

    private fun extractUtr(combined: String): String? {
        return UTR_REGEX.find(combined)?.let { match ->
            match.groupValues[1].ifEmpty { match.groupValues[2] }
        }?.takeIf { it.isNotBlank() }
    }

    private val CREDIT_SIGNAL_REGEX = Regex(
        """(?i)\b(?:credited\s+(?:to|in|into|with|by)|has\s+been\s+credited|is\s+credited|credited\s+(?:rs\.?|inr|₹)|deposited\s+(?:in|into|to)|received\s+(?:from|in|rs\.?|inr|₹|[0-9])|payment\s+(?:of\s+(?:rs\.?|inr|₹)?\s*[0-9.,]+\s+)?received|sent\s+you|paid\s+you|transferred\s+to\s+(?:your|a/c|acct|account)|added\s+to\s+(?:your|a/c|acct|account))\b"""
    )

    private val DIRECT_CREDIT_REGEX = Regex(
        """(?i)\b(?:credited|deposited|sent\s+you|paid\s+you)\b"""
    )

    fun parseCredit(
        packageName: String,
        title: String?,
        text: String?,
        bigText: String?,
        postTimeMs: Long
    ): ParsedTransaction? {
        val combined = listOfNotNull(title, text, bigText)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("\n")
        return parseCreditBody(combined, postTimeMs)
    }

    fun parseSmsCredit(
        sender: String?,
        body: String,
        timestampMs: Long
    ): ParsedTransaction? {
        val combined = listOfNotNull(sender?.trim(), body.trim())
            .filter { it.isNotEmpty() }
            .joinToString("\n")
        return parseCreditBody(combined, timestampMs)
    }

    private fun parseCreditBody(combined: String, timestampMs: Long): ParsedTransaction? {
        if (combined.isBlank()) return null
        if (USER_ACCOUNT_DEBIT_REGEX.containsMatchIn(combined)) return null
        if (!CREDIT_SIGNAL_REGEX.containsMatchIn(combined)) return null
        if (!DIRECT_CREDIT_REGEX.containsMatchIn(combined) && !PAYMENT_CONTEXT_REGEX.containsMatchIn(combined)) return null
        if (Regex("""(?i)\b(?:otp|one\s+time\s+password|verification\s+code|requesting|collect\s+request|failed|declined|unsuccessful)\b""").containsMatchIn(combined)) {
            return null
        }

        val amountMatch = AMOUNT_REGEX.find(combined) ?: return null
        val amountClean = amountMatch.groupValues[1].replace(",", "")
        val amountPaise = runCatching {
            BigDecimal(amountClean).multiply(BigDecimal(100)).longValueExact()
        }.getOrNull() ?: return null
        if (amountPaise <= 0L) return null

        return ParsedTransaction(
            amountPaise = amountPaise,
            merchantRaw = "Money Credited",
            utr = extractUtr(combined),
            spentAtMs = timestampMs,
            source = TransactionSource.NOTIFICATION,
            transactionStatus = TransactionStatus.NORMAL,
            transactionType = TransactionType.CREDIT
        )
    }
}
