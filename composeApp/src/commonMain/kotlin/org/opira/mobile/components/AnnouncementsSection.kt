package org.opira.mobile.components

// Model

data class AnnouncementItem(
    val label: String,
    val type: AnnouncementType = AnnouncementType.Info,
    val meta: String? = null,
)

enum class AnnouncementType { New, Update, Info, Alert }

fun defaultAnnouncements(): List<AnnouncementItem> = listOf(
    AnnouncementItem(
        label = "New: Curated collections for Sci‑Fi, Mystery, and Romance are now available.",
        type = AnnouncementType.New,
        meta = "Collections • Sep 10"
    ),
    AnnouncementItem(
        label = "Update: Faster search results with improved relevance ranking.",
        type = AnnouncementType.Update,
        meta = "Search • Sep 08"
    ),
    AnnouncementItem(
        label = "Service: Night mode contrast has been refined for readability.",
        type = AnnouncementType.Info,
        meta = "Display • Sep 07"
    ),
    AnnouncementItem(
        label = "Policy: Privacy policy updated to clarify data retention for favorites.",
        type = AnnouncementType.Info,
        meta = "Policy • Sep 05"
    ),
    AnnouncementItem(
        label = "New: Weekly staff picks now feature indie authors.",
        type = AnnouncementType.New,
        meta = "Editorial • Sep 04"
    ),
    AnnouncementItem(
        label = "Update: Book detail pages now show series order when available.",
        type = AnnouncementType.Update,
        meta = "Details • Sep 02"
    ),
    AnnouncementItem(
        label = "Alert: Scheduled maintenance on Sep 12, 02:00–02:15. Brief downtime expected.",
        type = AnnouncementType.Alert,
        meta = "Maintenance"
    ),
    // Added more announcements for a richer marquee
    AnnouncementItem(
        label = "Info: Tip — Pull to refresh your library on mobile.",
        type = AnnouncementType.Info,
        meta = "Tips • Sep 10"
    ),
    AnnouncementItem(
        label = "Update: Performance — Home loads 30% faster on first launch.",
        type = AnnouncementType.Update,
        meta = "Performance • Sep 09"
    ),
    AnnouncementItem(
        label = "New: Offline reading for saved books (beta).",
        type = AnnouncementType.New,
        meta = "Beta • Sep 10"
    ),
    AnnouncementItem(
        label = "Alert: Search reindex at 03:00 — brief slowdowns possible.",
        type = AnnouncementType.Alert,
        meta = "Maintenance"
    ),
    AnnouncementItem(
        label = "Info: Community reading challenge this weekend — join in!",
        type = AnnouncementType.Info,
        meta = "Events • Sep 10"
    ),
    AnnouncementItem(
        label = "Update: Fix — Resolved sign‑in glitch with Google accounts.",
        type = AnnouncementType.Update,
        meta = "Bugfix • Sep 06"
    ),
    AnnouncementItem(
        label = "New: Share highlights directly to your Notes app.",
        type = AnnouncementType.New,
        meta = "Sharing • Sep 08"
    ),
    AnnouncementItem(
        label = "Info: Reminder — Enable notifications to catch new releases.",
        type = AnnouncementType.Info,
        meta = "Tips • Sep 10"
    ),
)
