package com.roastspend.app.domain.parser

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import com.roastspend.app.domain.parser.TransactionType

@Serializable
private data class NotificationFixture(
    val id: String,
    val packageName: String,
    val title: String? = null,
    val text: String? = null,
    val bigText: String? = null,
    val postTimeMs: Long,
    val expectedAmountPaise: Long,
    val expectedMerchant: String,
    val expectedUtr: String? = null
)

class NotificationParserTest {

    @Test
    fun `parses all real-device style JSON fixtures`() {
        val stream = requireNotNull(
            javaClass.classLoader?.getResourceAsStream("fixtures/upi_notifications.json")
        ) { "Missing fixtures/upi_notifications.json" }
        val jsonText = stream.bufferedReader().use { it.readText() }
        val fixtures = Json.decodeFromString<List<NotificationFixture>>(jsonText)

        for (fixture in fixtures) {
            val parsed = NotificationParser.parse(
                packageName = fixture.packageName,
                title = fixture.title,
                text = fixture.text,
                bigText = fixture.bigText,
                postTimeMs = fixture.postTimeMs
            )
            assertNotNull("Fixture '${fixture.id}' failed to parse", parsed)
            assertEquals("Amount mismatch for '${fixture.id}'", fixture.expectedAmountPaise, parsed!!.amountPaise)
            assertEquals("Merchant mismatch for '${fixture.id}'", fixture.expectedMerchant, parsed.merchantRaw)
            assertEquals("UTR mismatch for '${fixture.id}'", fixture.expectedUtr, parsed.utr)
        }
    }

    @Test
    fun `parses PhonePe notification with UTR`() {
        val result = NotificationParser.parse(
            packageName = "com.phonepe.app",
            title = "Paid ₹120.00 to Sri Sai Bakery",
            text = "Paid ₹120.00 to Sri Sai Bakery via PhonePe. UPI Ref: 435218904512",
            bigText = null,
            postTimeMs = 1734528000000L
        )
        assertNotNull(result)
        assertEquals(12000L, result!!.amountPaise)
        assertEquals("Sri Sai Bakery", result.merchantRaw)
        assertEquals("435218904512", result.utr)
    }

    @Test
    fun `parses GPay notification ending with merchant name`() {
        val result = NotificationParser.parse(
            packageName = "com.google.android.apps.nbu.paisa.user",
            title = "Ramesh Tea Stall",
            text = "You paid ₹45 to Ramesh Tea Stall",
            bigText = null,
            postTimeMs = 1734528020000L
        )
        assertNotNull(result)
        assertEquals(4500L, result!!.amountPaise)
        assertEquals("Ramesh Tea Stall", result.merchantRaw)
        assertNull(result.utr)
    }

    @Test
    fun `parses Paytm notification with comma and decimal`() {
        val result = NotificationParser.parse(
            packageName = "net.one97.paytm",
            title = "Payment Successful",
            text = "Paid Rs.1,250.50 to Swiggy. Ref No: 435218909988",
            bigText = null,
            postTimeMs = 1734528100000L
        )
        assertNotNull(result)
        assertEquals(125050L, result!!.amountPaise)
        assertEquals("Swiggy", result.merchantRaw)
        assertEquals("435218909988", result.utr)
    }

    @Test
    fun `parses HDFC SMS From AC To merchant`() {
        val result = NotificationParser.parse(
            packageName = "com.google.android.apps.messaging",
            title = "VK-HDFCBK",
            text = "Amt Sent Rs.20.00 From HDFC Bank A/C *1234 To Tea Point On 18-12-26 Ref 435218901122",
            bigText = null,
            postTimeMs = 1734528200000L
        )
        assertNotNull(result)
        assertEquals(2000L, result!!.amountPaise)
        assertEquals("Tea Point", result.merchantRaw)
        assertEquals("435218901122", result.utr)
    }

    @Test
    fun `parses SBI SMS with trf to`() {
        val result = NotificationParser.parse(
            packageName = "com.samsung.android.messaging",
            title = "VM-SBIUPI",
            text = "Dear UPI user A/C X1234 debited by 85.0 on date 18Dec26 trf to Zomato Refno 435218907766",
            bigText = null,
            postTimeMs = 1734528300000L
        )
        assertNotNull(result)
        assertEquals(8500L, result!!.amountPaise)
        assertEquals("Zomato", result.merchantRaw)
        assertEquals("435218907766", result.utr)
    }

    @Test
    fun `parses ICICI SMS with merchant credited and bare UPI colon UTR`() {
        val result = NotificationParser.parse(
            packageName = "com.google.android.apps.messaging",
            title = "JM-ICICIB",
            text = "ICICI Bank Acct XX567 debited for Rs 350.00 on 18-Dec-26; Uber India credited. UPI:435218903344",
            bigText = null,
            postTimeMs = 1734528400000L
        )
        assertNotNull(result)
        assertEquals(35000L, result!!.amountPaise)
        assertEquals("Uber India", result.merchantRaw)
        assertEquals("435218903344", result.utr)
    }

    @Test
    fun `parses uncomma 4-digit 5-digit and Indian lakh amounts without truncation`() {
        val r1 = NotificationParser.parse("com.phonepe.app", null, "Paid Rs 1250.00 to FreshMart", null, 1L)
        val r2 = NotificationParser.parse("net.one97.paytm", null, "Paid Rs.12500 to Rent Owner", null, 2L)
        val r3 = NotificationParser.parse("com.google.android.apps.messaging", null, "Sent Rs 1,00,000.00 to Landlord", null, 3L)

        assertEquals(125000L, r1!!.amountPaise)
        assertEquals(1250000L, r2!!.amountPaise)
        assertEquals(10000000L, r3!!.amountPaise)
    }

    @Test
    fun `parses VPA and masks embedded 10-digit phone number`() {
        val plain = NotificationParser.parse("in.org.npci.upiapp", null, "Paid ₹50 to ramesh@ybl", null, 1L)
        val phoneVpa = NotificationParser.parse("com.google.android.apps.nbu.paisa.user", null, "You paid ₹75 to 9876543210@ybl", null, 2L)

        assertEquals("ramesh@ybl", plain!!.merchantRaw)
        assertEquals("******3210@ybl", phoneVpa!!.merchantRaw)
    }

    @Test
    fun `accepts debit with cashback promo footer`() {
        val result = NotificationParser.parse(
            packageName = "net.one97.paytm",
            title = null,
            text = "Paid ₹99 to Metro Rail. Win cashback on next ride!",
            bigText = null,
            postTimeMs = 1L
        )
        assertNotNull(result)
        assertEquals(9900L, result!!.amountPaise)
        assertEquals("Metro Rail", result.merchantRaw)
    }

    @Test
    fun `rejects credits OTPs collect requests and accepts evidenced unknown payment app`() {
        assertNull(NotificationParser.parse("com.google.android.apps.messaging", null, "Rs.500.00 credited to your A/C XX1234", null, 1L))
        assertNull(NotificationParser.parse("com.google.android.apps.messaging", null, "Your OTP for UPI is 482910", null, 1L))
        assertNull(NotificationParser.parse("com.phonepe.app", null, "Ramesh is requesting ₹200", null, 1L))
        val unknownPaymentApp = NotificationParser.parse("com.example.upi", "Payment sent", "Paid ₹100 to Tea", null, 1L)
        assertNotNull(unknownPaymentApp)
        assertEquals(10_000L, unknownPaymentApp!!.amountPaise)
        assertNull(NotificationParser.parse("com.example.app", "Offer", "₹100 cashback available", null, 1L))
        assertNull(NotificationParser.parse("com.example.app", "Balance", "₹100", null, 1L))
    }

    @Test
    fun `reads bigText when text is truncated`() {
        val result = NotificationParser.parse(
            packageName = "com.google.android.apps.messaging",
            title = "VK-HDFCBK",
            text = "Amt Sent Rs.20.00...",
            bigText = "Amt Sent Rs.20.00 From HDFC Bank A/C *1234 To Tea Point On 18-12-26 Ref 435218901122",
            postTimeMs = 1000L
        )
        assertNotNull(result)
        assertEquals(2000L, result!!.amountPaise)
        assertEquals("Tea Point", result.merchantRaw)
        assertEquals("435218901122", result.utr)
    }

    @Test
    fun `parseCredit detects credited and deposited alerts`() {
        val c1 = NotificationParser.parseCredit(
            "com.google.android.apps.messaging",
            "HDFC",
            "Rs.500.00 credited to your A/C XX1234",
            null,
            1000L
        )
        assertNotNull(c1)
        assertEquals(50_000L, c1!!.amountPaise)
        assertEquals(TransactionType.CREDIT, c1.transactionType)

        val c2 = NotificationParser.parseCredit(
            "com.phonepe.app",
            null,
            "Received ₹250 from Ramesh",
            null,
            2000L
        )
        assertNotNull(c2)
        assertEquals(TransactionType.CREDIT, c2!!.transactionType)
        assertEquals(25_000L, c2!!.amountPaise)
    }

    @Test
    fun `parseSmsDebit works independent of messaging app package`() {
        val sms = NotificationParser.parseSmsDebit(
            sender = "VM-HDFCBK",
            body = "Sent Rs.145.00 From HDFC Bank A/C *1234 To Tea Point On 19/12/26 Ref 435218901234",
            timestampMs = 1734600000000L
        )
        assertNotNull(sms)
        assertEquals(14500L, sms!!.amountPaise)
        assertEquals("Tea Point", sms.merchantRaw)
    }

    @Test
    fun `parseSmsCredit detects bank credit SMS`() {
        val credit = NotificationParser.parseSmsCredit(
            sender = "AX-AXISBK",
            body = "Your A/C XX9988 is credited with INR 2,500.00 on 19-Dec-26.",
            timestampMs = 1734600005000L
        )
        assertNotNull(credit)
        assertEquals(250_000L, credit!!.amountPaise)
    }

    @Test
    fun `rejects failed declined OTP and generic redacted notifications`() {
        assertNull(
            NotificationParser.parseSmsDebit(
                "VM-SBIINB",
                "Transaction of Rs.500.00 failed due to insufficient balance.",
                1000L
            )
        )
        assertNull(
            NotificationParser.parseSmsCredit(
                "JM-HDFCBK",
                "OTP is 482910 for Rs.500.00 credited request. Do not share.",
                1000L
            )
        )
        assertNull(
            NotificationParser.parse(
                "com.phonepe.app",
                "PhonePe",
                "Notification from PhonePe",
                null,
                1000L
            )
        )
    }

    @Test
    fun `credit notifications are never misclassified as debits`() {
        val creditCases = listOf(
            "Ramesh sent you ₹500",
            "Payment of Rs.500 received via PhonePe",
            "Dear Customer, A/c X1234 is credited by Rs.500.00",
            "Rs 500.00 credited in your A/C XX1234"
        )
        creditCases.forEach { msg ->
            assertNull("Debit parser must reject credit: $msg", NotificationParser.parse("com.phonepe.app", null, msg, null, 1000L))
            assertNotNull("Credit parser must accept credit: $msg", NotificationParser.parseCredit("com.phonepe.app", null, msg, null, 1000L))
            assertNull("SMS debit parser must reject credit: $msg", NotificationParser.parseSmsDebit("VM-HDFCBK", msg, 1000L))
            assertNotNull("SMS credit parser must accept credit: $msg", NotificationParser.parseSmsCredit("VM-HDFCBK", msg, 1000L))
        }

        // ICICI debit with "; Uber India credited." must still be DEBIT, not credit
        val iciciDebit = "ICICI Bank Acct XX567 debited for Rs 350.00 on 18-Dec-26; Uber India credited. UPI:435218903344"
        assertNull(NotificationParser.parseSmsCredit("JM-ICICIB", iciciDebit, 1000L))
        assertNotNull(NotificationParser.parseSmsDebit("JM-ICICIB", iciciDebit, 1000L))
    }

    @Test
    fun `credit UTR is retained to merge same payment from UPI and bank SMS`() {
        val notification = NotificationParser.parseCredit(
            "com.phonepe.app", "Payment received", "₹1,200.00 from Ramesh. UPI Ref No 123456789012", null, 1000L
        )
        val sms = NotificationParser.parseSmsCredit(
            "VM-HDFCBK", "Your A/C XX1234 credited with INR 1,200.00. UTR 123456789012", 1500L
        )

        assertNotNull(notification)
        assertNotNull(sms)
        assertEquals(TransactionType.CREDIT, notification!!.transactionType)
        assertEquals(120_000L, notification.amountPaise)
        assertEquals(notification.amountPaise, sms!!.amountPaise)
        assertEquals("123456789012", notification.utr)
        assertEquals(notification.utr, sms.utr)
    }

    @Test
    fun `outgoing bank wording stays debit and normal unambiguous payments parse`() {
        val outgoing = NotificationParser.parseSmsDebit(
            "VM-HDFCBK", "Your A/C XX1234 debited by Rs 325.00 for UPI to Cafe. UTR 123456789013", 1000L
        )
        val incoming = NotificationParser.parseSmsCredit(
            "VM-HDFCBK", "Rs.800.00 received from Anil to your account. Ref 123456789014", 1000L
        )

        assertNotNull(outgoing)
        assertEquals(TransactionType.DEBIT, outgoing!!.transactionType)
        assertNull(NotificationParser.parseSmsCredit("VM-HDFCBK", "Your A/C debited by Rs 325.00", 1000L))
        assertNotNull(incoming)
        assertEquals(TransactionType.CREDIT, incoming!!.transactionType)
        assertNull(NotificationParser.parseSmsDebit("VM-HDFCBK", "Rs.800.00 received from Anil to your account", 1000L))
    }

    @Test
    fun `redacted and amount-free credit wording never produces an expense`() {
        val noAmount = "Payment received"
        val redacted = "Your A/C credited; amount hidden"
        assertNull(NotificationParser.parseCredit("com.phonepe.app", null, noAmount, null, 1000L))
        assertNull(NotificationParser.parse("com.phonepe.app", null, noAmount, null, 1000L))
        assertNull(NotificationParser.parseSmsCredit("VM-HDFCBK", redacted, 1000L))
        assertNull(NotificationParser.parseSmsDebit("VM-HDFCBK", redacted, 1000L))
    }

    @Test
    fun `source adapters accept evidence without a package allowlist and reject ambiguous text`() {
        val upi = UpiNotificationAdapter.parseDebit(
            packageName = "com.example.newpaymentapp",
            title = "Payment complete",
            text = "Paid ₹75.00 to Metro Cafe via UPI",
            bigText = null,
            postTimeMs = 1000L
        )
        val sms = BankSmsAdapter.parseCredit(
            sender = "VM-UNKNOWNBK",
            body = "Your A/C credited with INR 400.00. UTR 123456789015",
            receivedAtMs = 2000L
        )

        assertNotNull(upi)
        assertEquals(TransactionType.DEBIT, upi!!.transactionType)
        assertNotNull(sms)
        assertEquals(TransactionType.CREDIT, sms!!.transactionType)
        assertNull(UpiNotificationAdapter.parseDebit("com.example.app", "Message", "Paid ₹75", null, 1000L))
        assertNull(BankSmsAdapter.parseCredit("VM-UNKNOWNBK", "₹400 received", 2000L))
    }
}
