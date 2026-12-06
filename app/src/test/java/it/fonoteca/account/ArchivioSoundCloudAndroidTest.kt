package it.fonoteca.account

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

/**
 * W12b: chi aggiorna l'app ritrova SoundCloud collegato. Il file è soundcloud.xml delle SharedPreferences salvato
 * dall'emulatore (prima-W11.tar, profilo pubblico "soundcloud"), letto con le regole di tipo di Android: getInt su un
 * valore scritto con putLong si rompe, come sul telefono.
 */
class ArchivioSoundCloudAndroidTest {
    private fun fileVero(): Map<String, Any> = PreferenzeDaXml.leggi(javaClass.getResourceAsStream("/shared_prefs/soundcloud.xml")!!.readBytes())

    @Test fun ilFileDelTelefonoSiLeggeComePrima() {
        val archivio = ArchivioSoundCloudAndroid(PreferenzeFinte(fileVero().toMutableMap()))
        assertEquals(ProfiloSoundCloudSalvato("SoundCloud", "https://soundcloud.com/soundcloud", 870, 18), archivio.leggi())
        assertEquals(193L, archivio.id())
    }

    @Test fun loStatoDelPannelloDalFileDelTelefono() {
        val sc = CollegamentoSoundCloud(ArchivioSoundCloudAndroid(PreferenzeFinte(fileVero().toMutableMap())), { error("niente database") },
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
        sc.inizializza()
        assertEquals(StatoSoundCloud("SoundCloud", "https://soundcloud.com/soundcloud", 870, 18), sc.stato.value)
    }

    @Test fun leScrittureDannoLoStessoFileConGliStessiTipi() {
        val valori = mutableMapOf<String, Any>()
        val archivio = ArchivioSoundCloudAndroid(PreferenzeFinte(valori))
        archivio.salvaProfilo("SoundCloud", "https://soundcloud.com/soundcloud", 193L)
        archivio.salvaConteggi(870, 18)
        assertEquals(fileVero(), valori)
        assertEquals(fileVero().mapValues { it.value::class }, valori.mapValues { it.value::class })
        archivio.cancella()
        assertTrue(valori.isEmpty())
        assertEquals(ProfiloSoundCloudSalvato(), archivio.leggi())
        assertEquals(0L, archivio.id())
    }

    /** Il formato XML con cui Android salva le SharedPreferences (string, int, long, boolean, float). */
    private object PreferenzeDaXml {
        fun leggi(xml: ByteArray): Map<String, Any> {
            val radice = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.inputStream()).documentElement
            val figli = radice.childNodes
            return (0 until figli.length).mapNotNull { figli.item(it) as? Element }.associate { e ->
                val v = e.getAttribute("value")
                e.getAttribute("name") to when (e.tagName) {
                    "string" -> e.textContent
                    "int" -> v.toInt()
                    "long" -> v.toLong()
                    "boolean" -> v.toBooleanStrict()
                    "float" -> v.toFloat()
                    else -> error("Tipo ${e.tagName} non previsto")
                }
            }
        }
    }

    /** SharedPreferences in memoria con i cast di SharedPreferencesImpl: il tipo sbagliato dà ClassCastException. */
    private class PreferenzeFinte(private val valori: MutableMap<String, Any>) : SharedPreferences {
        override fun getAll(): Map<String, *> = valori.toMap()
        override fun getString(k: String, d: String?) = valori[k]?.let { it as String } ?: d
        override fun getStringSet(k: String, d: Set<String>?) = throw UnsupportedOperationException()
        override fun getInt(k: String, d: Int) = valori[k]?.let { it as Int } ?: d
        override fun getLong(k: String, d: Long) = valori[k]?.let { it as Long } ?: d
        override fun getFloat(k: String, d: Float) = valori[k]?.let { it as Float } ?: d
        override fun getBoolean(k: String, d: Boolean) = valori[k]?.let { it as Boolean } ?: d
        override fun contains(k: String) = k in valori
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = Modifica()

        private inner class Modifica : SharedPreferences.Editor {
            private val nuovi = mutableMapOf<String, Any>()
            private var svuota = false
            override fun putString(k: String, v: String?) = metti(k, v!!)
            override fun putStringSet(k: String, v: Set<String>?) = throw UnsupportedOperationException()
            override fun putInt(k: String, v: Int) = metti(k, v)
            override fun putLong(k: String, v: Long) = metti(k, v)
            override fun putFloat(k: String, v: Float) = metti(k, v)
            override fun putBoolean(k: String, v: Boolean) = metti(k, v)
            override fun remove(k: String) = throw UnsupportedOperationException()
            override fun clear(): SharedPreferences.Editor { svuota = true; return this }
            private fun metti(k: String, v: Any): SharedPreferences.Editor { nuovi[k] = v; return this }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (svuota) valori.clear()
                valori.putAll(nuovi)
            }
        }
    }
}
