package com.calorie.app.logic

import com.calorie.app.data.Dish
import com.calorie.app.data.Entry
import com.calorie.app.data.WeightMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TransferTest {
    private fun sample() = TransferPayload(
        version = "1.1",
        created = 1_700_000_000_000,
        backup = BackupData(
            exported = 1_700_000_000_000, profile = null,
            entries = listOf(Entry(day = 20_000, ts = 1_700_000_000_000, meal = "lunch", name = "Гречка", grams = 250.0, kcal = 300.0, protein = 10.0, fat = 3.0, carbs = 60.0, source = "photo")),
            weights = listOf(WeightMark(20_000, 82.5)),
            dishes = listOf(Dish("гречка", "Гречка", 120.0, 4.0, 1.2, 24.0, 250.0, 3, 1_700_000_000_000, true, "4601234567890")),
            photos = mapOf("гречка" to byteArrayOf(1, 2, 3)),
        ),
        prefs = mapOf(
            "sex" to "male", "height_cm" to 180, "birth_date" to 7000L, "goal_kg" to 75.5f, "goal_seen" to true,
            "ai_requests" to 12, "theme" to "dark", "tags" to setOf("a", "b"),
        ),
        keys = mapOf(Provider.CLAUDE to "sk-ant-test", Provider.GEMINI to "AIza-test"),
        language = "ru",
    )

    @Test
    fun linkRoundTrip() {
        val l = Transfer.newLink("192.168.1.23", 41234)
        val back = Transfer.parseLink(l.url)
        assertNotNull(back)
        assertEquals("192.168.1.23", back!!.host)
        assertEquals(41234, back.port)
        assertEquals(l.token, back.token)
        assertTrue(l.key.contentEquals(back.key))
        // The key is only after '#': browsers do not send it.
        assertFalse(l.base.contains(l.url.substringAfter('#')))
    }

    @Test
    fun foreignLinksRejected() {
        val l = Transfer.newLink("192.168.1.23", 41234)
        val key = l.url.substringAfter('#')
        assertNull(Transfer.parseLink("https://192.168.1.23:41234/${l.token}#$key"))
        assertNull(Transfer.parseLink("http://8.8.8.8:41234/${l.token}#$key"))
        assertNull(Transfer.parseLink("http://example.com:41234/${l.token}#$key"))
        assertNull(Transfer.parseLink("http://192.168.1.23/${l.token}#$key"))
        assertNull(Transfer.parseLink("http://192.168.1.23:41234/${l.token}"))
        assertNull(Transfer.parseLink("http://192.168.1.23:41234/xyz#$key"))
        assertNull(Transfer.parseLink("http://192.168.1.23:41234/${l.token}#AAAA"))
        assertNull(Transfer.parseLink("4601234567890"))
    }

    @Test
    fun privateAddresses() {
        listOf("10.0.0.1", "172.16.0.1", "172.31.255.254", "192.168.43.1").forEach { assertTrue(it, Transfer.isPrivateIpv4(it)) }
        listOf("172.32.0.1", "100.64.0.1", "8.8.8.8", "192.168.1", "192.168.01.1", "192.168.1.256", "localhost").forEach {
            assertFalse(it, Transfer.isPrivateIpv4(it))
        }
    }

    @Test
    fun subnets() {
        assertTrue(Transfer.inSubnet("192.168.43.1", "192.168.43.77", 24))
        assertFalse(Transfer.inSubnet("192.168.44.1", "192.168.43.77", 24))
        assertTrue(Transfer.inSubnet("10.1.2.3", "10.200.0.1", 8))
        assertFalse(Transfer.inSubnet("10.0.2.16", "10.0.2.15", 32))
        assertFalse(Transfer.inSubnet("bad", "10.0.2.15", 24))
    }

    @Test
    fun sealOpen() {
        val key = Transfer.newLink("10.0.0.1", 1).key
        val plain = "привет ".repeat(1000).toByteArray()
        val sealed = Transfer.seal(plain, key)
        assertTrue("gzip makes repetition small", sealed.size < plain.size / 10)
        assertTrue(Transfer.open(sealed, key).contentEquals(plain))
    }

    @Test
    fun wrongKeyOrDamage() {
        val key = Transfer.newLink("10.0.0.1", 1).key
        val sealed = Transfer.seal("data".toByteArray(), key)
        fun expectBadKey(b: ByteArray, k: ByteArray) {
            try {
                Transfer.open(b, k)
                fail()
            } catch (e: TransferException) {
                assertEquals(TransferError.BAD_KEY, e.error)
            }
        }
        expectBadKey(sealed, Transfer.newLink("10.0.0.1", 1).key)
        expectBadKey(sealed.copyOf().also { it[it.size - 3] = (it[it.size - 3] + 1).toByte() }, key)
        try {
            Transfer.open(byteArrayOf(1, 2, 3), key)
            fail()
        } catch (e: TransferException) {
            assertEquals(TransferError.NOT_OURS, e.error)
        }
    }

    @Test
    fun payloadRoundTrip() {
        val p = Transfer.parse(Transfer.toJson(sample()))
        assertEquals("1.1", p.version)
        assertEquals("ru", p.language)
        assertEquals(mapOf(Provider.CLAUDE to "sk-ant-test", Provider.GEMINI to "AIza-test"), p.keys)
        assertEquals(1, p.backup.entries.size)
        assertEquals("Гречка", p.backup.entries[0].name)
        assertEquals(82.5, p.backup.weights[0].kg, 0.0)
        assertEquals("4601234567890", p.backup.dishes[0].barcode)
        assertTrue(p.backup.photos.getValue("гречка").contentEquals(byteArrayOf(1, 2, 3)))
        // Types survive: SharedPreferences throw on getInt of a Long.
        assertEquals(180, p.prefs["height_cm"])
        assertEquals(7000L, p.prefs["birth_date"])
        assertEquals(75.5f, p.prefs["goal_kg"])
        assertEquals(true, p.prefs["goal_seen"])
        assertEquals(setOf("a", "b"), p.prefs["tags"])
    }

    @Test
    fun notOursOrTooNew() {
        fun error(json: String): TransferError? = try {
            Transfer.parse(json)
            null
        } catch (e: TransferException) {
            e.error
        }
        assertEquals(TransferError.NOT_OURS, error("not json"))
        assertEquals(TransferError.NOT_OURS, error("""{"app":"other","transfer":1}"""))
        assertEquals(TransferError.TOO_NEW, error("""{"app":"calorie","transfer":99}"""))
        val newerBackup = Transfer.toJson(sample()).replace("\"format\":${Backup.FORMAT}", "\"format\":99")
        assertEquals(TransferError.TOO_NEW, error(newerBackup))
    }

    @Test
    fun badPrefValuesSkipped() {
        val o = Transfer.encodePrefs(mapOf("a" to 1, "b" to "x"))
        o.put("c", org.json.JSONObject().put("t", "zz").put("v", 1))
        o.put("d", org.json.JSONObject().put("t", "i").put("v", "nope"))
        assertEquals(mapOf("a" to 1, "b" to "x"), Transfer.decodePrefs(o))
    }

    @Test
    fun partsOfSettings() {
        assertEquals(TransferPart.PROFILE, Transfer.partOf("birth_year"))
        assertEquals(TransferPart.PROFILE, Transfer.partOf("custom_kcal"))
        assertEquals(TransferPart.DISHES, Transfer.partOf("cooked_mine"))
        assertEquals(TransferPart.AI, Transfer.partOf("ai_nano_usd"))
        assertEquals(TransferPart.AI, Transfer.partOf("gem_today"))
        assertEquals(TransferPart.AI, Transfer.partOf("gone_gemini-3-5-flash-lite"))
        assertEquals(TransferPart.AI, Transfer.partOf("recognizer"))
        assertNull(Transfer.partOf("key_status"))
        assertNull(Transfer.partOf("gemini_key_status"))
        assertEquals(TransferPart.SETTINGS, Transfer.partOf("theme"))
        assertEquals(TransferPart.SETTINGS, Transfer.partOf("hc_export"))
        assertEquals(TransferPart.SETTINGS, Transfer.partOf("something_new"))
    }

    @Test
    fun prefsPlanTakesChosenPartsWhole() {
        val have = setOf("birth_year", "height_cm", "theme", "ai_requests", "key_status", "gemini_key_status")
        val incoming = mapOf<String, Any>(
            "birth_date" to 7000L, "height_cm" to 180, "theme" to "dark", "ai_requests" to 5,
            "key_status" to "ok", "gemini_key_status" to "bad",
        )
        val plan = Transfer.prefsPlan(have, incoming, setOf(TransferPart.PROFILE, TransferPart.AI), setOf(Provider.CLAUDE))
        // The old birth year goes, or it would sit beside the full date.
        assertEquals(setOf("birth_year"), plan.remove)
        assertEquals(mapOf("birth_date" to 7000L, "height_cm" to 180, "ai_requests" to 5, "key_status" to "ok"), plan.put)

        val none = Transfer.prefsPlan(have, incoming, setOf(TransferPart.SETTINGS), emptySet())
        assertEquals(emptySet<String>(), none.remove)
        assertEquals(mapOf<String, Any>("theme" to "dark"), none.put)
    }

    @Test
    fun pageCarriesLinkHandling() {
        val html = Transfer.page("T <x>", "text", "Open", "APK", "GitHub", "com.calorie.app")
        assertTrue(html.contains("T &lt;x&gt;"))
        assertTrue(html.contains("scheme=calorie;package=com.calorie.app"))
        assertTrue(html.contains(Transfer.RELEASES))
        assertTrue(html.contains("/+$/"))
        // Every way off the page leaves the link in the clipboard for a freshly installed app.
        assertTrue(html.contains("execCommand('copy')"))
        listOf("open", "apk", "gh").forEach { assertTrue(it, html.contains("id=\"$it\"")) }
    }
}
