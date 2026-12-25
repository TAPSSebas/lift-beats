package app.liftbeats.spike

// Android puts addresses in some error messages. Nobody needs those, so they are never shown, kept or shared.
private val ADDRESS = Regex(
    """/?\b(?:\d{1,3}\.){3}\d{1,3}\b(?::\d+)?|\b(?:[0-9A-Fa-f]{2}[-:]){5}[0-9A-Fa-f]{2}\b|/?(?<![\w:])(?:[0-9A-Fa-f]{0,4}:){3,7}[0-9A-Fa-f]{0,4}(?:%\w+)?(?![\w:])""",
)

fun withoutAddresses(text: String) = ADDRESS.replace(text, "(address)")
