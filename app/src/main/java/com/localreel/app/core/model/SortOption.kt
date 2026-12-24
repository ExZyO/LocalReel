package com.localreel.app.core.model

enum class SortOption(val label: String) {
    MODIFIED("Date Modified"),
    NAME("Title"),
    PLAYED_TIME("Recently Played"),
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

enum class LibraryCategory(val label: String) {
    FOLDERS("Folders"),
    ALL_VIDEOS("All Videos"),
    RECENTLY_PLAYED("Recently Played"),
    RECENTLY_ADDED("Recently Added"),
    MOST_PLAYED("Most Played"),
    BOOKMARKS("Bookmarks"),
    LONG_VIDEOS("Long Videos (>5m)")
}

enum class MainTab { LIBRARY, EQUALIZER, SEARCH, SETTINGS }
