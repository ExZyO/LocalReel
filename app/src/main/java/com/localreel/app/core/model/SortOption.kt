package com.localreel.app.core.model

enum class SortOption(val label: String) {
    MODIFIED_DESC("Modified (Newest)"),
    MODIFIED_ASC("Modified (Oldest)"),
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    SIZE_DESC("Size (Largest)"),
    DURATION_DESC("Duration (Longest)"),
    CUSTOM("Custom Order"),
    SHUFFLE("Shuffle")
}
