package com.localreel.app.core.model

enum class SortOption(val label: String) {
    MODIFIED("Date Modified"),
    NAME("Title"),
    PLAYED_TIME("Recently Played"),
    RATING("Rating"),
    DURATION("Length"),
    SIZE("Size"),
    CUSTOM("Custom Order"),
    SHUFFLE("Shuffle")
}

enum class BrowserViewMode(val label: String) {
    HIERARCHY("Folders Hierarchy"),
    ALL_FOLDERS("All Folders"),
    ALL_FILES("All Files")
}

enum class LayoutMode(val label: String) {
    GRID("Grid"),
    LIST("List")
}

enum class AspectMode(val label: String) {
    FIT("Fit"),
    FILL("Crop / Fill"),
    STRETCH("Stretch")
}

enum class AudioRouteType(val label: String) {
    SPEAKER("Phone Speaker"),
    BLUETOOTH("Bluetooth"),
    WIRED("Wired Headphones"),
    USB_DAC("USB DAC")
}

enum class LibraryCategory(val label: String) {
    FOLDERS("Folders"),
    PLAYLISTS("Playlists"),
    ALL_VIDEOS("All Videos"),
    TOP_RATED("Top Rated"),
    LOW_RATED("Low Rated"),
    RECENTLY_PLAYED("Recently Played"),
    RECENTLY_ADDED("Recently Added"),
    MOST_PLAYED("Most Played"),
    BOOKMARKS("Bookmarks"),
    LONG_VIDEOS("Long Videos (>5m)"),
    PRIVATE_VAULT("Private Vault"),
    TRASH_BIN("Trash Bin (7-Day)")
}

enum class MainTab { LIBRARY, EQUALIZER, SEARCH, SETTINGS }
