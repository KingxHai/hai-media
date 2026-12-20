package nl.haidonovan.haimedia

import nl.haidonovan.haimedia.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdaterParseTest {
    @Test fun relativeUrlAndNotes() {
        val i = Updater.parse("""{"versionCode":8,"versionName":"0.4.4","url":"hai-media.apk","sha256":"ABC","size":123,"notes":["a","b"]}""",
            "https://updates.example.com/hai-media.json")
        assertEquals(8, i.versionCode); assertEquals("https://updates.example.com/hai-media.apk", i.url)
        assertEquals("abc", i.sha256); assertEquals(listOf("a", "b"), i.notes); assertEquals(123L, i.size)
    }
    @Test fun minimalJson() {
        val i = Updater.parse("""{"versionCode":3}""", "https://updates.example.com/api/hai-media/versie")
        assertEquals("https://updates.example.com/api/hai-media/apk", i.url); assertNull(i.sha256); assertEquals(emptyList<String>(), i.notes)
    }
}
