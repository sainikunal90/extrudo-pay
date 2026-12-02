package com.extrudo.pay

/** One incoming UPI payment read from a notification or an SMS. */
data class Payment(
    val amount: Double,
    val payer: String,
    val ref: String,
)

/**
 * Reads "money received" messages from Paytm notifications and bank SMS.
 * Anything that is not clearly money coming in (payments you made, offers,
 * cashback, reminders, requests) is ignored.
 */
object PaymentParser {

    private val amountRe = Regex("""(?:₹|\brs\.?|\binr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)

    private val creditRe = Regex(
        """\b(received|credited|credit(?:ed)?\s+to|added\s+to\s+your|paid\s+you|sent\s+you|got\s+(?:₹|rs\.?|inr))""",
        RegexOption.IGNORE_CASE,
    )

    private val notCreditRe = Regex(
        """\b(debited|you\s+paid|paid\s+to|sent\s+to|money\s+sent|payment\s+(?:of\s+\S+\s+)?to|cashback|offer|reward|coupon|""" +
            """voucher|request(?:ed|s)?|collect|reminder|due|bill|failed|declined|unsuccessful|pending|refund|reversed|""" +
            """emi|loan|recharge|spent|withdrawn|otp)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val payerRe = Regex(
        """\bfrom\s+([A-Za-z][A-Za-z .'&-]{1,40}?)(?=\s+(?:on|via|in|to|at|for|upi|a/c|ac|ref|vpa)\b|\s*[.,!(\n·|:;]|\s+-|\s*$)""",
        RegexOption.IGNORE_CASE,
    )

    private val refRe = Regex(
        """(?:upi\s*ref(?:erence)?\.?\s*(?:no\.?|number|id)?|upi|utr(?:\s*no\.?)?|rrn|ref(?:erence)?\s*(?:no\.?|number|id))\D{0,6}(\d{12})\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Returns the payment, or null if the text isn't money received. */
    fun parse(text: String): Payment? {
        val t = text.replace(' ', ' ').replace(Regex("""\s+"""), " ").trim()
        if (t.isEmpty() || !creditRe.containsMatchIn(t) || notCreditRe.containsMatchIn(t)) return null
        val m = amountRe.find(t) ?: return null
        val amount = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        if (amount <= 0.0 || amount > 10_000_000.0) return null
        val payer = payerRe.find(t)?.groupValues?.get(1)?.trim()?.trimEnd('.', '-')?.takeIf { it.length >= 2 } ?: ""
        val ref = refRe.find(t)?.groupValues?.get(1) ?: ""
        return Payment(Math.round(amount * 100) / 100.0, payer, ref)
    }
}
