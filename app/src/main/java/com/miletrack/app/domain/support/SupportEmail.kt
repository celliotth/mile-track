package com.miletrack.app.domain.support

/** Kinds of message a user can send from Settings → Help & support. */
enum class SupportTopic(val label: String, val subject: String, val prompt: String) {
    PROBLEM(
        "Report a problem",
        "Problem report",
        "What happened? What did you expect to happen? (Screenshots help, attach them to this email.)",
    ),
    QUESTION("Ask a question", "Question", "What's your question?"),
    FEEDBACK("Send feedback or an idea", "Feedback", "What would make LocalMiles better for you?"),
}

/** Facts about the app and phone that help support troubleshoot. No trips or locations. */
data class SupportDiagnostics(
    val appVersion: String,
    val buildNumber: Int,
    val device: String,
    val androidVersion: String,
    val sdkInt: Int,
    val locale: String,
    val timeZone: String,
    val settingsLines: List<String>,
    val checks: List<Pair<String, Boolean>>,
)

object SupportEmail {
    /** Where support emails go. */
    const val ADDRESS = "crcdigitalcoop@gmail.com"

    fun subject(topic: SupportTopic, d: SupportDiagnostics) =
        "LocalMiles ${topic.subject} (v${d.appVersion})"

    fun body(topic: SupportTopic, d: SupportDiagnostics): String = buildString {
        appendLine(topic.prompt)
        appendLine()
        appendLine()
        appendLine()
        appendLine("----- Info for LocalMiles support -----")
        appendLine("(Helps us troubleshoot. It doesn't include your trips or locations.)")
        appendLine("App: LocalMiles ${d.appVersion} (build ${d.buildNumber})")
        appendLine("Phone: ${d.device}")
        appendLine("Android: ${d.androidVersion} (API ${d.sdkInt})")
        appendLine("Language: ${d.locale} · Time zone: ${d.timeZone}")
        d.settingsLines.forEach { appendLine(it) }
        if (d.checks.isNotEmpty()) {
            appendLine("Tracking checks:")
            d.checks.forEach { (name, ok) -> appendLine("  ${if (ok) "OK " else "NEEDS FIX"} · $name") }
        }
    }

    fun mailtoUri(address: String, subject: String, body: String): String =
        "mailto:" + address + "?subject=" + encode(subject) + "&body=" + encode(body)

    private fun encode(s: String): String =
        java.net.URLEncoder.encode(s, Charsets.UTF_8.name()).replace("+", "%20")
}
