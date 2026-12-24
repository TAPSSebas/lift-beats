package app.liftbeats.settings

/** How phones may connect to each other. */
enum class Via(val label: String, val note: String) {
    AUTO("Automatic", "Uses Wi-Fi, and Bluetooth when Wi-Fi does not work."),
    WIFI("Wi-Fi", "Only Wi-Fi. Best sound and range."),
    BLUETOOTH("Bluetooth", "Only Bluetooth. Works with Wi-Fi off, but over a shorter distance and with more delay."),
}
