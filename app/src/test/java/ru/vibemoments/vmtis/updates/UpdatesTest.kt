package ru.vibemoments.vmtis.updates

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.catalog.AndroidSource
import ru.vibemoments.vmtis.catalog.Channel
import ru.vibemoments.vmtis.catalog.GroupedApp
import ru.vibemoments.vmtis.catalog.OfficialCatalogState
import ru.vibemoments.vmtis.catalog.SourceFeedState
import ru.vibemoments.vmtis.core.InstalledApp

class UpdatesTest {
    private val releases = Channel.entries.mapIndexed { i, channel ->
        "official" to AndroidRelease("App", null, null, null, "org.example.app", "v$i",
            3000000000L + i, channel, "https://example.invalid/app.apk", "a".repeat(64),
            1L, null, null, null, if (channel == Channel.PREVIEW) 35 else null, null)
    }

    private fun channels(code: Long, api: Int = 35) = availableUpdates(
        releases, mapOf("org.example.app" to InstalledApp("org.example.app", "old", code)), api
    ).map { it.release.channel }

    private val source = AndroidSource("App", null, "https://example.invalid", listOf(releases.first().second))
    private val update = UpdateCandidate(
        "official", releases.first().second, InstalledApp("org.example.app", "old", 1),
    )

    @Test fun skippedEntriesDoNotBlockValidNotificationsOrForceRetry() {
        val state = OfficialCatalogState(feeds = mapOf("official" to SourceFeedState.Ready(source, skipped = 1)))
        assertEquals(true, state.hasFreshFeeds())
        assertEquals(listOf(update), state.freshCandidates(listOf(update)))
        assertEquals(false, OfficialCatalogState().hasFreshFeeds())
    }

    @Test fun oldScreenCannotDismissANewerBackgroundNotification() {
        val screen = OfficialCatalogState(feeds = mapOf("official" to SourceFeedState.Ready(source, 0)), checkedAt = 1)
        val latest = screen.copy(checkedAt = 2)
        val empty = UpdateCheckResult(emptyList(), 1)
        assertEquals(false, screen.canClearUpdates(latest, empty))
        assertEquals(false, latest.canClearUpdates(latest, empty.copy(candidates = listOf(update))))
        assertEquals(false, latest.canClearUpdates(latest, empty.copy(error = "Incomplete")))
        val cached = latest.copy(fromCache = true)
        assertEquals(false, cached.canClearUpdates(cached, empty))
        assertEquals(true, latest.canClearUpdates(latest, empty))
    }

    @Test fun partialRefreshOnlyNotifiesFreshSourcesAndKeepsLastUnavailableVersions() {
        val state = OfficialCatalogState(feeds = mapOf(
            "official" to SourceFeedState.Ready(source, skipped = 0),
            "cached" to SourceFeedState.Ready(source, skipped = 0, fromCache = true),
            "missing" to SourceFeedState.Failed("Сеть недоступна"),
        ), fromCache = true)
        val cached = update.copy(sourceId = "cached")
        val missing = update.copy(sourceId = "missing")
        assertEquals(false, state.hasFreshFeeds())
        assertEquals(listOf(update), state.freshCandidates(listOf(update, cached, missing)))
        val previous = setOf(update.notificationKey(), cached.notificationKey(), missing.notificationKey())
        val newVersion = update.copy(release = releases[1].second).notificationKey()
        assertEquals(setOf(newVersion, cached.notificationKey(), missing.notificationKey()),
            state.notificationHistory(previous, setOf(newVersion)))
    }

    @Test fun notificationIdentityIgnoresDisplayTextButSeparatesSourcesAndLongVersionCodes() {
        val previous = setOf(update.notificationKey())
        val renamed = update.copy(release = update.release.copy(name = "New name", version = "new"))
        assertEquals(true, renamed.notificationKey() in previous)
        assertEquals(false, update.copy(sourceId = "another").notificationKey() in previous)
        assertEquals(false, update.copy(release = update.release.copy(versionCode = 3000000000L + (1L shl 32))).notificationKey() in previous)
    }

    @Test fun allNewerChannelsAreReported() {
        assertEquals(Channel.entries.toList(), channels(1))
        assertEquals(listOf(Channel.BETA, Channel.PREVIEW), channels(3000000000L))
    }

    @Test fun skipsIncompatibleCurrentOlderAndMissingPackages() {
        assertEquals(listOf(Channel.BETA), channels(3000000000L, 34))
        assertEquals(emptyList<Channel>(), channels(3000000002L))
        assertEquals(0, availableUpdates(releases, emptyMap(), 35).size)
    }

    @Test fun betaFallsBackToCompatibleStableBeforeComparingWithInstalledVersion() {
        val stable = releases[0].second.copy(versionCode = 101, minSdk = 26)
        val beta = releases[1].second.copy(versionCode = 102, minSdk = 35)
        val app = GroupedApp(stable.packageName, mapOf(Channel.STABLE to stable, Channel.BETA to beta))
        val installed = mapOf(stable.packageName to update.installed.copy(versionCode = 100))
        fun candidate(api: Int, channel: Channel): Long? {
            val release = app.latestAllowedBy(channel, api) ?: return null
            return availableUpdates(listOf("official" to release), installed, api).single().release.versionCode
        }
        assertEquals(101L, candidate(34, Channel.BETA))
        assertEquals(102L, candidate(35, Channel.BETA))
        assertEquals(101L, candidate(35, Channel.STABLE))
        assertEquals(null, candidate(25, Channel.PREVIEW))
    }

    @Test fun devCanFallBackToBetaAndUnknownSdkIsCheckedWhenInstalling() {
        val app = GroupedApp("org.example.app", releases.associate { it.second.channel to it.second })
        assertEquals(Channel.BETA, app.latestAllowedBy(Channel.PREVIEW, 34)?.channel)
        assertEquals(Channel.PREVIEW, app.latestAllowedBy(Channel.PREVIEW, 35)?.channel)
    }

    @Test fun selectedChannelIsAnInclusiveCeilingAndPicksNewestAllowedCode() {
        val app = GroupedApp("org.example.app", mapOf(
            Channel.STABLE to releases[0].second.copy(versionCode = 500),
            Channel.BETA to releases[1].second.copy(versionCode = 300),
            Channel.PREVIEW to releases[2].second.copy(versionCode = 700),
        ))

        assertEquals(Channel.STABLE, app.latestAllowedBy(Channel.STABLE)?.channel)
        assertEquals(Channel.STABLE, app.latestAllowedBy(Channel.BETA)?.channel)
        assertEquals(Channel.PREVIEW, app.latestAllowedBy(Channel.PREVIEW)?.channel)
        assertEquals(null, GroupedApp("org.example.empty", mapOf(Channel.PREVIEW to releases[2].second)).latestAllowedBy(Channel.STABLE))
    }
}
