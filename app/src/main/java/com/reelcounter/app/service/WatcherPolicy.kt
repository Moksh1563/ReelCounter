package com.reelcounter.app.service

/** Whether Reel Counter's accessibility service should be switched on. */
enum class AccessState { ON, OFF }

/** One usage event of an activity: it came to the front (RESUMED) or left it (GONE). */
data class FrontEvent(val time: Long, val type: Type, val pkg: String, val className: String?) {
    enum class Type { RESUMED, GONE }
}

/**
 * "Only on in Instagram & YouTube": the accessibility service is on only while one of those apps
 * is in front, so payment apps (Google Pay and others) never see it enabled. Pure logic, no
 * Android types. Anything unknown means OFF, the safe answer for payment apps.
 */
object WatcherPolicy {
    enum class Action { ENABLE, DISABLE }

    /**
     * ON only with the screen on and unlocked and every resumed activity ([resumed], package by
     * "package/class", see [resumedSet]) belonging to a tracked, counted app. In split screen or a
     * freeform window, any other app on screen (a payment app, the launcher) means OFF.
     */
    fun desired(resumed: Map<String, String>, enabledTrackedPackages: Set<String>, screenOn: Boolean, unlocked: Boolean): AccessState {
        val pkgs = resumed.values.toSet()
        val trackedInFront = pkgs.isNotEmpty() && pkgs.all { it in enabledTrackedPackages }
        return if (screenOn && unlocked && trackedInFront) AccessState.ON else AccessState.OFF
    }

    /** What to write to reach [desired]; null when already there, so the setting is not rewritten. */
    fun nextAction(desired: AccessState, currentlyEnabled: Boolean): Action? = when {
        desired == AccessState.ON && !currentlyEnabled -> Action.ENABLE
        desired == AccessState.OFF && currentlyEnabled -> Action.DISABLE
        else -> null
    }

    /**
     * The activities resumed now: [previous] updated with [events], oldest first (a stable sort, so
     * the list order breaks ties). RESUMED adds "package/class", GONE removes it. A missed GONE
     * leaves a stale entry, which can only turn the answer of [desired] to OFF, the safe side.
     */
    fun resumedSet(events: List<FrontEvent>, previous: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap(previous)
        for (event in events.sortedBy { it.time }) {
            val key = "${event.pkg}/${event.className.orEmpty()}"
            when (event.type) {
                FrontEvent.Type.RESUMED -> out[key] = event.pkg
                FrontEvent.Type.GONE -> out.remove(key)
            }
        }
        return out
    }

    /**
     * Front app from (time, package) pairs of activity-resumed usage events: the newest wins (the
     * later one in the list on equal times); [previous] is kept when there are no events.
     */
    fun latestForeground(events: List<Pair<Long, String>>, previous: String?): String? {
        var best: Pair<Long, String>? = null
        for (event in events) {
            if (best == null || event.first >= best.first) best = event
        }
        return best?.second ?: previous
    }
}
