package com.roastspend.app.domain.parser

/** Android notification source boundary. Unknown packages are considered only when message text
 * contains the same explicit amount and payment-direction evidence used for known apps. */
object UpiNotificationAdapter {
    fun parseDebit(
        packageName: String,
        title: String?,
        text: String?,
        bigText: String?,
        postTimeMs: Long
    ): ParsedTransaction? = NotificationParser.parse(packageName, title, text, bigText, postTimeMs)

    fun parseCredit(
        packageName: String,
        title: String?,
        text: String?,
        bigText: String?,
        postTimeMs: Long
    ): ParsedTransaction? = NotificationParser.parseCredit(packageName, title, text, bigText, postTimeMs)
}

/** Standard SMS_RECEIVED source boundary; independent of the app that displays SMS messages. */
object BankSmsAdapter {
    fun parseDebit(sender: String?, body: String, receivedAtMs: Long): ParsedTransaction? =
        NotificationParser.parseSmsDebit(sender, body, receivedAtMs)

    fun parseCredit(sender: String?, body: String, receivedAtMs: Long): ParsedTransaction? =
        NotificationParser.parseSmsCredit(sender, body, receivedAtMs)
}
