package it.fonoteca.ui

import it.fonoteca.Marchio
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.aggiornamenti.Aggiornamenti
import it.fonoteca.aggiornamenti.Diagnostica
import it.fonoteca.aggiornamenti.Novita
import it.fonoteca.aggiornamenti.Rilascio
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.launch

/** All'apertura: se c'è una versione più nuova, l'avviso con le novità (compiti 9 e 26). */
@Composable
fun AvvisoAggiornamento() {
    val tema = LocalTema.current
    val ctx = LocalContext.current
    val ambito = rememberCoroutineScope()
    val rilascio by Aggiornamenti.trovato.collectAsState()
    var avanzamento by remember { mutableStateOf<Float?>(null) }
    var errore by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { Aggiornamenti.controlla(ctx)?.let { Aggiornamenti.trovato.value = it } }
    val r = rilascio ?: return
    Finestra({ if (avanzamento == null) Aggiornamenti.trovato.value = null }) {
        Text("È disponibile un aggiornamento", style = tema.stileTitolo(20.sp))
        Text("${Marchio.NOME} ${r.versione}", style = tema.stileTesto(14.sp, FontWeight.SemiBold, tema.colori.accento), modifier = Modifier.padding(top = 4.dp))
        if (Diagnostica.erroriRecenti >= 2) Text("Ultimamente ricerca o riproduzione non funzionano bene: questo aggiornamento probabilmente risolve.",
            style = tema.stileTesto(14.sp, FontWeight.Medium, tema.colori.accento2), modifier = Modifier.padding(top = 8.dp))
        if (r.note.isNotBlank()) Text(r.note, style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(top = 8.dp))
        Text("Si installa sopra la versione attuale: libreria, playlist e brani archiviati restano.",
            style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(top = 8.dp))
        avanzamento?.let { a ->
            Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(4.dp).background(tema.colori.bordo)) {
                Box(Modifier.fillMaxWidth(a).fillMaxHeight().background(tema.pennelloMateriale()))
            }
        }
        errore?.let { Text(it, style = tema.stileTesto(13.sp, colore = tema.colori.accento2), modifier = Modifier.padding(top = 8.dp)) }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
            if (avanzamento == null) {
                Bottone("Più tardi") { Aggiornamenti.trovato.value = null }
                Bottone("Aggiorna", principale = true) {
                    if (!Aggiornamenti.puoInstallare(ctx)) { Aggiornamenti.apriPermessoInstallazione(ctx); errore = "Consenti a ${Marchio.NOME} di installare app, poi torna qui e tocca di nuovo Aggiorna."; return@Bottone }
                    errore = null; avanzamento = 0f
                    ambito.launch {
                        runCatching { Aggiornamenti.scarica(ctx, r) { avanzamento = it } }
                            .onSuccess { apk ->
                                // Prima di aprire l'installatore: file completo, stessa app, versione più nuova, stessa firma.
                                val motivo = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Aggiornamenti.verifica(ctx, r, apk) }
                                avanzamento = null
                                if (motivo != null) errore = motivo else { Aggiornamenti.installa(ctx, apk); Aggiornamenti.trovato.value = null }
                            }
                            .onFailure { avanzamento = null; errore = "Download non riuscito. Controlla la connessione e riprova." }
                    }
                }
            } else Text("Scarico… ${((avanzamento ?: 0f) * 100).toInt()}%", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(12.dp))
        }
    }
}

/** Al primo avvio dopo un aggiornamento, una volta sola: che cosa c'è di nuovo (P7a). */
@Composable
fun AvvisoNovita() {
    val tema = LocalTema.current
    val ctx = LocalContext.current
    var aperta by remember { mutableStateOf(Novita.daMostrare(ctx)) }
    if (!aperta) return
    val chiudi = { Novita.segnaViste(ctx); aperta = false }
    Finestra(chiudi) {
        Text("Novità di ${Marchio.NOME} ${Novita.VERSIONE}", style = tema.stileTitolo(20.sp))
        Novita.ELENCO.forEach { riga ->
            Row(Modifier.padding(top = 10.dp)) {
                Text("•", style = tema.stileTesto(14.sp, FontWeight.SemiBold, tema.colori.accento), modifier = Modifier.width(16.dp))
                Text(riga, style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.testoTenue))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
            Bottone("Bello, grazie", principale = true, alTocco = chiudi)
        }
    }
}

/** Telefoni con risparmio energetico aggressivo (Xiaomi, Redmi, POCO e simili): la musica a schermo spento (compito 10). */
object Batteria {
    private val marche = setOf("xiaomi", "redmi", "poco", "huawei", "honor", "oppo", "vivo", "realme", "oneplus", "samsung")
    fun telefonoAggressivo() = Build.MANUFACTURER.lowercase() in marche || Build.BRAND.lowercase() in marche
    fun xiaomi() = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")
    fun esclusa(ctx: Context) = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

    @SuppressLint("BatteryLife")
    fun chiediEsclusione(ctx: Context) = runCatching {
        ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.recoverCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    /** MIUI/HyperOS: pagina "Avvio automatico" della Sicurezza; se non c'è, i dettagli dell'app. */
    fun apriAvvioAutomatico(ctx: Context) = runCatching {
        ctx.startActivity(Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.recoverCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Guida al primo avvio sui telefoni che fermano le app in sottofondo; si riapre da Impostazioni. */
@Composable
fun GuidaBatteria(forzata: Boolean = false, chiudi: () -> Unit = {}) {
    val tema = LocalTema.current
    val ctx = LocalContext.current
    val pref = remember { ctx.getSharedPreferences("primo_avvio", Context.MODE_PRIVATE) }
    var aperta by remember { mutableStateOf(forzata || (!pref.getBoolean("guida_batteria", false) && Batteria.telefonoAggressivo() && !Batteria.esclusa(ctx))) }
    if (!aperta) return
    val fine = { pref.edit().putBoolean("guida_batteria", true).apply(); aperta = false; chiudi() }
    Finestra(fine) {
        Text("Musica a schermo spento", style = tema.stileTitolo(20.sp))
        Text("Per risparmiare batteria, " + (if (Batteria.xiaomi()) "i telefoni Xiaomi fermano" else "alcuni telefoni fermano") +
            " le app in sottofondo e la musica si interrompe. Due passaggi, una volta sola:",
            style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(top = 8.dp))
        Text("1. Ottimizzazione batteria: scegli \"Consenti\" (o \"Nessuna restrizione\").", style = tema.stileTesto(14.sp), modifier = Modifier.padding(top = 10.dp))
        Bottone(if (Batteria.esclusa(ctx)) "Fatto ✓" else "Apri ottimizzazione batteria", principale = true) { Batteria.chiediEsclusione(ctx) }
        if (Batteria.xiaomi()) {
            Text("2. Avvio automatico: attiva l'interruttore accanto a ${Marchio.NOME}.", style = tema.stileTesto(14.sp), modifier = Modifier.padding(top = 6.dp))
            Bottone("Apri avvio automatico", principale = true) { Batteria.apriAvvioAutomatico(ctx) }
            Text("Se la musica si ferma ancora: Impostazioni → App → ${Marchio.NOME} → Risparmio batteria → Nessuna restrizione.",
                style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(top = 6.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { Bottone("Ho finito", alTocco = fine) }
    }
}
