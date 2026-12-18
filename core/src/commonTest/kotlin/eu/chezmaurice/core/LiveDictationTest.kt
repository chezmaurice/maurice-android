package eu.chezmaurice.core

import eu.chezmaurice.core.dictation.DictationCapability
import eu.chezmaurice.core.dictation.LiveDictation
import eu.chezmaurice.core.dictation.pcm16kWav
import eu.chezmaurice.core.net.MauriceJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveDictationTest {
    @Test fun theSocketIsTheHouseholdsOwn() {
        assertEquals("wss://maison.test/api/dictation/live", LiveDictation.socketUrl("https://maison.test/"))
        assertEquals("ws://192.168.1.4:8787/api/dictation/live", LiveDictation.socketUrl("http://192.168.1.4:8787"))
    }

    @Test fun eventsAreReadByTheirType() {
        assertEquals("ready" to null, LiveDictation.event("""{"type":"ready"}"""))
        assertEquals("text" to "Bonjour", LiveDictation.event("""{"type":"text","text":"Bonjour"}"""))
        assertEquals("done" to "Bonjour.", LiveDictation.event("""{"type":"done","text":"Bonjour."}"""))
        assertNull(LiveDictation.event("not json"))
        assertNull(LiveDictation.event("""{"text":"no type"}"""))
    }

    @Test fun anOlderServerOffersNoLiveStream() {
        assertFalse(MauriceJson.decodeFromString(DictationCapability.serializer(), """{"available":true,"engine":"scaleway"}""").realtime)
        assertTrue(MauriceJson.decodeFromString(DictationCapability.serializer(), """{"available":true,"engine":"mistral","realtime":true}""").realtime)
    }

    @Test fun pcmIsWrappedAsAWav() {
        val wav = pcm16kWav(ByteArray(3200))
        assertEquals(44 + 3200, wav.size)
        assertEquals("RIFF", wav.decodeToString(0, 4))
        assertEquals("WAVE", wav.decodeToString(8, 12))
        // 16 000 Hz, little-endian, at byte 24; the data's length at byte 40.
        assertEquals(listOf(0x80, 0x3E, 0, 0), wav.slice(24..27).map { it.toInt() and 0xff })
        assertEquals(listOf(0x80, 0x0C, 0, 0), wav.slice(40..43).map { it.toInt() and 0xff })
    }
}
