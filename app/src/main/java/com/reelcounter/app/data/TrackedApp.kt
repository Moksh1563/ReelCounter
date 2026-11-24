package com.reelcounter.app.data

/**
 * Short-form video surfaces we know how to detect.
 * [packages] lists every package name the app ships under.
 * [color] is an ARGB value used for charts and chips.
 */
enum class TrackedApp(
    val displayName: String,
    val feedName: String,
    val packages: Set<String>,
    val color: Long,
) {
    INSTAGRAM("Instagram", "Reels", setOf("com.instagram.android"), 0xFFE1306C),
    YOUTUBE("YouTube", "Shorts", setOf("com.google.android.youtube"), 0xFFFF0000),
    TIKTOK("TikTok", "For You", setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"), 0xFF25F4EE),
    FACEBOOK("Facebook", "Reels", setOf("com.facebook.katana"), 0xFF1877F2),
    SNAPCHAT("Snapchat", "Spotlight", setOf("com.snapchat.android"), 0xFFFFC400);

    companion object {
        private val byPackage: Map<String, TrackedApp> by lazy {
            entries.flatMap { app -> app.packages.map { it to app } }.toMap()
        }

        fun fromPackage(pkg: String?): TrackedApp? = pkg?.let { byPackage[it] }

        fun fromName(name: String): TrackedApp? = entries.firstOrNull { it.name == name }

        val allPackages: Set<String> get() = byPackage.keys
    }
}
