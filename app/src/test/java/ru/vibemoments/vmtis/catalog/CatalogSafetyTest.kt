package ru.vibemoments.vmtis.catalog

import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import javax.xml.parsers.DocumentBuilderFactory

class CatalogSafetyTest {
    @Test fun onlyOfficialPackagesAreRequestedForVisibility() {
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml"))
        val queries = manifest.getElementsByTagName("queries").item(0) as org.w3c.dom.Element
        val packages = queries.getElementsByTagName("package")
        val names = (0 until packages.length).map {
            packages.item(it).attributes.getNamedItem("android:name").nodeValue
        }
        assertEquals(OfficialCatalog.BUNDLED.sources.map { it.packageName }.toSet(), names.toSet())
        val permissions = manifest.getElementsByTagName("uses-permission")
        assertFalse((0 until permissions.length).any {
            permissions.item(it).attributes.getNamedItem("android:name").nodeValue == "android.permission.QUERY_ALL_PACKAGES"
        })
    }

    private val source = "https://example.invalid/apps.json"
    private val record = """{"name":"App","packageName":"com.example.app","channel":"preview",
        "version":"1.0","versionCode":3000000001,"size":42,"sha256":"${"a".repeat(64)}",
        "downloadURL":"https://example.invalid/app.apk"}"""

    private fun parse(records: String, schema: String = "1") = AndroidSourceParser.parse(
        """{"platform":"android","schemaVersion":$schema,"apps":[$records]}""", source,
    )

    @Test fun unsupportedFieldsDoNotSilentlyWeakenVerification() {
        assertFalse(parse(record, "\"1\"").isSuccess)
        assertFalse(parse(record.replace("3000000001", "\"3000000001\"")).isSuccess)
        assertFalse(parse(record.replace(":42", ":\"42\"")).isSuccess)
        assertFalse(parse(record.replace("\"1.0\"", "true")).isSuccess)
        val invalid = record.replace("{", """{"signingCertificateSha256":"invalid",""")
        val mixed = parse("$invalid,$record")
        assertEquals(1, mixed.skippedEntries)
        assertEquals(3000000001L, mixed.source!!.releases.single().versionCode)
    }

    @Test fun displayMetadataCannotInjectControlsAndBadIconsAreOptional() {
        val fields = """{"iconURL":"https://localhost/icon","developerName":"VMT\n\u202EApp","""
        val release = parse(record.replace("{", fields)).source!!.releases.single()
        assertEquals("VMT  App", release.developerName)
        assertNull(release.iconUrl)
    }

    @Test fun malformedOrUnapprovedEntriesDoNotReplaceOfficialSources() {
        val trusted = OfficialCatalog.BUNDLED.sources.first()
        val entry = """{"id":"${trusted.id}","url":"${trusted.url}"}"""
        val catalog = OfficialCatalogParser.parse(
            """{"schemaVersion":1,"sources":[null,{"id":[]},{"id":"${trusted.id}","url":"$source"},$entry,$entry]}""",
        )
        assertEquals(listOf(trusted), catalog.sources)
        assertEquals("ru.vibemoments.krasava", catalog.sources.single().packageName)
    }

    @Test fun obsoleteDevCannotInstallOrMaskANewerUnsupportedEntry() {
        val dev = record.replace("preview", "dev")
        val old = dev.replace("3000000001", "3000000000")
        val result = parse("$old,$record")
        assertEquals(Channel.PREVIEW, result.source!!.releases.single().channel)
        assertEquals(0, result.skippedEntries)
        assertFalse(parse(old).isSuccess)
        assertEquals(1, parse("$dev,$record").skippedEntries)
        assertEquals(1, parse("${old.replace("com.example.app", "com.other.app")},$record").skippedEntries)
    }

    @Test fun urlsAndResolvedAddressesAreCheckedSeparately() {
        requirePublicHttps(source)
        listOf("http://example.invalid", "https://user:pw@example.invalid", "https://127.0.0.1",
            "https://localhost.", "https://192.168.0.2", "https://[::1]", "https://127.1").forEach {
            assertThrows(IllegalArgumentException::class.java) { requirePublicHttps(it) }
        }
        assertFalse(isPublicAddress(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 3))))
        assertFalse(isPublicAddress(InetAddress.getByAddress(byteArrayOf(100, 64, 0, 3))))
        assertFalse(isPublicAddress(InetAddress.getByAddress(ByteArray(16).apply { this[0] = 0xfd.toByte() })))
        assertTrue(isPublicAddress(InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8))))
    }

    @Test fun responseLimitWorksWithoutContentLengthAndPreservesBody() {
        val exact = Buffer().writeUtf8("1234").asResponseBody()
        exact.requireWithin(4)
        assertEquals("1234", exact.string())
        val oversized = Buffer().writeUtf8("12345").asResponseBody()
        assertThrows(IOException::class.java) { oversized.requireWithin(4) }
    }
}
