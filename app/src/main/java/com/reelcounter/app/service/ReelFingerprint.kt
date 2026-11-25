package com.reelcounter.app.service

import com.reelcounter.app.data.TrackedApp
import java.security.MessageDigest

/**
 * Identifies a short video by the text around it (creator, caption, audio label), so the same
 * video can be recognised when it is shown again. Pure logic, no Android types.
 *
 * Only a hash leaves this object; the text itself is never stored.
 *
 * Normalisation keeps the fingerprint stable for one video and distinct across videos:
 * - counters ("1.2K likes", "Like this video along with 12,345 other people") lose their
 *   numbers, and pure counters / timestamps disappear; numbers inside captions are kept, so
 *   "part 1" and "part 2" stay different,
 * - relative post times ("2h ago", "45 minutes ago") are removed,
 * - button labels whose state flips (Follow/Following, Like/Unlike, Mute...) are dropped,
 * - each string is cut at its first line break and to its first [MAX_WORDS] words (at most
 *   [MAX_CHARS] characters), so a collapsed caption ("... more", about one line) and the
 *   expanded one match, while "part 1" / "part 2" still differ,
 * - strings are de-duplicated and sorted, so the order views are read in does not matter.
 *
 * A fingerprint with fewer than [MIN_WORDS] distinct words (for example only the creator name,
 * when a creator posts many caption-less videos) cannot tell videos apart, so none is returned.
 */
object ReelFingerprint {
    private const val MAX_WORDS = 5
    private const val MAX_CHARS = 40
    private const val MIN_LETTERS_PER_STRING = 3
    private const val MIN_WORDS = 3
    private const val HASH_HEX_CHARS = 32

    private val NUMBER = Regex("""\d[\d.,:]*\s*[kmb]?(?![\p{L}])""")
    private val NOT_WORD = Regex("""[^\p{L}\p{N}@#_.]+""")
    private val SPACES = Regex("""\s+""")
    private val TRAILING_MORE = Regex("""(?:\s|…|\.{3})\s*more\s*$""")
    private val RELATIVE_TIME = Regex(
        """\b\d+\s*(?:seconds?|secs?|minutes?|mins?|hours?|hrs?|days?|weeks?|wks?|months?|mo|years?|yrs?|[smhdwy])\b(?:\s+ago)?"""
    )
    private val TIME_WORDS = Regex("""\b(?:ago|just now|yesterday)\b""")

    /** Labels of UI controls and counters, after normalisation. Never part of a fingerprint. */
    private val UI_LABELS = setOf(
        "like", "liked", "unlike", "likes", "comment", "comments", "share", "shares", "send",
        "save", "saved", "remove from saved", "remix", "more", "more options", "options", "menu",
        "follow", "following", "followed", "unfollow", "subscribe", "subscribed", "unsubscribe",
        "join", "joined", "dislike", "disliked", "views", "view", "replies", "reply",
        "mute", "muted", "unmute", "sound on", "sound off", "audio is muted", "audio is on",
        "pause", "paused", "play", "playing", "video", "reels", "reel", "shorts", "short",
        "original audio", "camera", "back", "close", "search", "home", "profile", "create",
        "new notifications", "new notification", "notifications", "inbox", "activity",
    )

    /** Words that mark a string as a counter or control: its numbers are live counts, not content. */
    private val COUNTER_WORDS = setOf(
        "like", "likes", "liked", "comment", "comments", "view", "views", "share", "shares",
        "people", "other", "others", "subscriber", "subscribers", "follower", "followers",
        "reply", "replies", "remix", "remixes", "save", "saves", "send", "sends",
    )

    /** Words that say nothing about which video it is. */
    private val FILLER_WORDS = setOf("original", "audio", "sound", "music", "by", "·")

    /** Fingerprint for the reel whose on-screen texts are [texts], or null when too little is readable. */
    fun of(app: TrackedApp, texts: List<String>): String? {
        val parts = texts.mapNotNull(::normalize).toSortedSet()
        val words = parts.flatMap { it.split(' ') }.filter { it.isNotBlank() && it !in FILLER_WORDS }.toSet()
        if (words.size < MIN_WORDS) return null
        return hash(app.name + "\u0001" + parts.joinToString("\u0001"))
    }

    internal fun normalize(raw: String): String? {
        var t = raw.substringBefore('\n').lowercase()
        if (t.startsWith("liked by")) return null // changes as friends like it
        t = TRAILING_MORE.replace(t, "")
        t = RELATIVE_TIME.replace(t, " ")
        t = TIME_WORDS.replace(t, " ")
        val withoutNumbers = clean(NUMBER.replace(t, " "))
        if (withoutNumbers in UI_LABELS) return null
        val isCounter = withoutNumbers.split(' ').any { it in COUNTER_WORDS }
        val kept = if (isCounter) withoutNumbers else clean(t)
        if (kept.count { it.isLetter() } < MIN_LETTERS_PER_STRING) return null
        return kept.split(' ').take(MAX_WORDS).joinToString(" ").take(MAX_CHARS).trim()
    }

    private fun clean(s: String): String = SPACES.replace(NOT_WORD.replace(s, " "), " ").trim().trimEnd('.').trim()

    private fun hash(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(HASH_HEX_CHARS)
    }
}

/** How many reels to record for one landing. */
object LandingPolicy {
    /**
     * - A [revisit] (a reel this session already passed, scrolled back to) never counts.
     * - With a [fingerprint], the landed reel counts once per day, plus the [skipped] reels
     *   passed over on the way (they can't be fingerprinted).
     * - Without one (text not readable), fall back to the position-based [fallbackNewReels].
     */
    fun reelsToRecord(
        fingerprint: String?,
        alreadySeenToday: Boolean,
        fallbackNewReels: Int,
        revisit: Boolean = false,
        skipped: Int = 0,
    ): Int = when {
        revisit -> 0
        fingerprint == null -> fallbackNewReels.coerceAtLeast(0)
        else -> (if (alreadySeenToday) 0 else 1) + skipped.coerceAtLeast(0)
    }
}
