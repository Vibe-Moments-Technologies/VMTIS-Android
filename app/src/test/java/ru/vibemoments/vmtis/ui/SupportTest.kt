package ru.vibemoments.vmtis.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.vibemoments.vmtis.BuildConfig
import ru.vibemoments.vmtis.catalog.OfficialCatalogState
import ru.vibemoments.vmtis.catalog.SourceFeedState
import ru.vibemoments.vmtis.core.InstallIssue

class SupportTest {
    @Test fun onlyAppOwnedFieldsAreShared() {
        val catalog = OfficialCatalogState(feeds = mapOf("private" to SourceFeedState.Failed("https://example.invalid/?token=test")))
        val header = "VMT Insider Store ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" +
            (if (BuildConfig.DEBUG) " · debug" else "") + "\nAndroid API 35\nРаздел — "
        assertEquals(header + "Установка APK\nКод ошибки — INTEGRITY",
            supportReport(HelpTopic.INSTALL, InstallIssue.INTEGRITY, 35, catalog))
        assertEquals(header + "Как выбрать канал", supportReport(HelpTopic.CHANNELS, InstallIssue.NETWORK, 35, catalog))
        assertEquals(header + "Каталог и обновления\nИсточников — 1, из кеша — 0, недоступно — 1\nПропущено записей — 0",
            supportReport(HelpTopic.CATALOG, null, 35, catalog))
    }
}
