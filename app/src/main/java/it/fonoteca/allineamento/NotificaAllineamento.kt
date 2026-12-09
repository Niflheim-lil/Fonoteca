package it.fonoteca.allineamento

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import it.fonoteca.MainActivity
import it.fonoteca.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * La notifica del freno sul telefono in secondo piano (fase 5, piano 2.6, fetta Z8b): "Brotify: una domanda
 * sull'allineamento con «PC di casa»", che apre Impostazioni, Telefono e PC. L'unica notifica dell'allineamento:
 * - parte solo quando una domanda del freno arriva (o resta senza risposta) mentre Brotify non è sullo schermo, una volta
 *   per domanda;
 * - sparisce quando la domanda ha risposta;
 * - senza il permesso delle notifiche non compare: la domanda aspetta nella sezione;
 * - la segue chi crea il motore, cioè solo con un PC abbinato: con zero abbinamenti niente di niente.
 */
class NotificaAllineamento(private val context: Context, private val allineamento: AllineamentoTelefono) {
    private val gestore = context.getSystemService(NotificationManager::class.java)

    /** Gli id dei PC con una domanda già notificata: tornare in secondo piano non la ripete. */
    private var notificate = emptySet<String>()

    /** Il PC della notifica che si vede adesso, null se non ce n'è. */
    private var mostrata: String? = null

    /** Segue le domande del [motore] e la visibilità di Brotify, finché vive [ambito]. */
    fun segui(motore: MotoreAllineamento, ambito: CoroutineScope) {
        ambito.launch {
            // Solo i PC ancora abbinati: con "Togli abbinamento" la domanda non avrà mai risposta e la notifica sparisce.
            combine(motore.domandeFreno, allineamento.sulloSchermo, allineamento.abbinati) { d, v, a ->
                d.filterKeys { id -> a.any { it.idAltro == id } } to v
            }.collect { (domande, sulloSchermo) ->
                notificate = notificate intersect domande.keys
                if (mostrata != null && mostrata !in domande) {
                    gestore.cancel(ID)
                    mostrata = null
                }
                if (sulloSchermo) return@collect
                val nuova = domande.values.firstOrNull { it.idAltro !in notificate } ?: return@collect
                if (mostra(nuova)) {
                    mostrata = nuova.idAltro
                    notificate = notificate + nuova.idAltro
                }
            }
        }
    }

    /** true se la notifica è partita. */
    private fun mostra(d: DomandaFreno): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        // Discreta (piano 2.6): nell'area delle notifiche, senza suono né vibrazione. Un canale già creato più forte scende
        // da solo a questa importanza, finché chi usa il telefono non l'ha cambiata a mano.
        gestore.createNotificationChannel(NotificationChannel(CANALE, TestiAllineamento.CANALE_NOTIFICHE, NotificationManager.IMPORTANCE_LOW))
        // Il nome scelto qui per quel PC, come nella sezione.
        val nomePc = allineamento.abbinati.value.firstOrNull { it.idAltro == d.idAltro }?.nomeAltro ?: d.nomeAltro
        val apri = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.APRI_TELEFONO_PC, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tocco = PendingIntent.getActivity(context, ID, apri, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notifica = NotificationCompat.Builder(context, CANALE)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle(TestiAllineamento.notificaFreno(nomePc))
            .setContentText(TestiAllineamento.freno(d.cancellazioni, sulPc = false))
            .setStyle(NotificationCompat.BigTextStyle().bigText(TestiAllineamento.freno(d.cancellazioni, sulPc = false)))
            .setContentIntent(tocco)
            .setOnlyAlertOnce(true)
            .build()
        gestore.notify(ID, notifica)
        return true
    }

    private companion object {
        const val CANALE = "allineamento"
        /** Diverso da quelli dell'Archivio (4242) e dell'importazione da Spotify (4343). */
        const val ID = 4444
    }
}
