package com.fpf.smartscan.constants

object PrefsNames {
    const val APP_PREFS = "AsyncStorage" // for backward compatibility, changing will break!
}

object PrefsKeys {
    const val SETTINGS = "app_settings" // for backward compatibility
    const val UPDATES = "UPDATES_KEY"
    const val SORT_BY_CONCEPT_ITEMS = "SORT_BY_CONCEPT_ITEMS"
    const val SORT_BY_COLLECTION_ITEMS = "SORT_BY_COLLECTION_ITEMS"
    const val RECENT_SEARCHES_KEY = "RECENT_SEARCHES_KEY"
    const val HAS_SYNCED_CLUSTERS = "HAS_SYNCED_CLUSTERS"

    const val HAS_COMPLETED_INITIAL_DEDUPE_V2 = "HAS_COMPLETED_INITIAL_DEDUPE_V2"
    const val ALLOWED_TAG_COLLECTIONS = "ALLOWED_TAG_COLLECTIONS"
    const val ALLOWED_AUTO_COLLECTIONS = "ALLOWED_AUTO_COLLECTIONS"

    const val RECENT_CONCEPT_REMINDERS = "RECENT_CONCEPT_REMINDERS"
}