package it.fonoteca.account

import android.content.SharedPreferences

/**
 * Il profilo SoundCloud del telefono nelle SharedPreferences "soundcloud" di sempre: stesse chiavi, stessi tipi (id
 * Long, mi_piace e playlist Int), stessi predefiniti e stesse scritture con apply(). Chi aggiorna l'app ritrova il
 * suo profilo com'era, senza migrazioni. La logica sta nel comune (CollegamentoSoundCloud).
 */
class ArchivioSoundCloudAndroid(private val p: SharedPreferences) : ArchivioSoundCloud {
    override fun leggi() = ProfiloSoundCloudSalvato(p.getString("nome", null), p.getString("link", null), p.getInt("mi_piace", 0), p.getInt("playlist", 0))

    override fun id(): Long = p.getLong("id", 0L)

    override fun salvaProfilo(nome: String, link: String, id: Long) =
        p.edit().putString("nome", nome).putString("link", link).putLong("id", id).apply()

    override fun salvaConteggi(miPiace: Int, playlist: Int) = p.edit().putInt("mi_piace", miPiace).putInt("playlist", playlist).apply()

    override fun cancella() = p.edit().clear().apply()
}
