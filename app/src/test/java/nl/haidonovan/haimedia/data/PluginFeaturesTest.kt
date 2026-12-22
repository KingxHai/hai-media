package nl.haidonovan.haimedia.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginFeaturesTest {
    @Test fun readsTheFlag() {
        assertTrue(PluginFeatures.originalAudio("""{"version":"0.1.41","features":{"done":true,"originalAudio":true}}"""))
        assertFalse(PluginFeatures.originalAudio("""{"features":{"originalAudio":false}}"""))
    }

    @Test fun olderPluginOrOddAnswerIsOff() {
        assertFalse(PluginFeatures.originalAudio("""{"features":{"done":true}}"""))
        assertFalse(PluginFeatures.originalAudio("<html>"))
        assertFalse(PluginFeatures.originalAudio(""))
    }
}
