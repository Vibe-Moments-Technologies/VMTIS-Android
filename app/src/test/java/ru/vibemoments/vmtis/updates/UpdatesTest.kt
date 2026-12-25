package ru.vibemoments.vmtis.updates

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.catalog.Channel
import ru.vibemoments.vmtis.catalog.GroupedApp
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

    @Test fun allNewerChannelsAreReported() {
        assertEquals(Channel.entries.toList(), channels(1))
        assertEquals(listOf(Channel.BETA, Channel.PREVIEW), channels(3000000000L))
    }

    @Test fun skipsIncompatibleCurrentOlderAndMissingPackages() {
        assertEquals(listOf(Channel.BETA), channels(3000000000L, 34))
        assertEquals(emptyList<Channel>(), channels(3000000002L))
        assertEquals(0, availableUpdates(releases, emptyMap(), 35).size)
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
