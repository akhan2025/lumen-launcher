package app.lumen.tv.domain

/** Explicit, user-initiated entry points into the manufacturer's own settings UI. */
enum class DeviceControl(val label: String, val description: String) {
    System("System settings", "All settings supplied by your TV"),
    Network("Network", "Wi-Fi and connection settings"),
    Bluetooth("Bluetooth", "Pairing and connected accessories"),
    Display("Display", "Picture and display preferences"),
    Sound("Sound", "Audio and output preferences"),
    Storage("Storage", "Available space and storage management"),
    Screensaver("Screensaver", "The system's ambient display settings"),
}
