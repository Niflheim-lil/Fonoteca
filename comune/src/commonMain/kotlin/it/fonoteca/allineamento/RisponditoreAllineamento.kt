package it.fonoteca.allineamento

import java.security.SecureRandom

/** Com'è finito un collegamento arrivato al telefono. */
sealed interface CollegamentoRicevuto {
    /** Il PC si è abbinato: la chiave è già nell'archivio. */
    class Abbinato(val abbinamento: Abbinamento) : CollegamentoRicevuto

    /** Un PC abbinato ha aperto una sessione. */
    class Sessione(val canale: CanaleSicuro) : CollegamentoRicevuto
}

/**
 * Il telefono risponde a un collegamento in arrivo (il PC chiama sempre, piano 3.1). Il primo messaggio deve arrivare
 * entro [ProtocolloAllineamento.ATTESA_PROVA_MS] e una sessione deve avere la prova valida entro lo stesso tempo;
 * l'abbinamento invece aspetta che sul telefono scrivano il codice.
 */
object RisponditoreAllineamento {
    /**
     * [sportello] è lo sportello aperto da "Abbina un PC", null se il telefono non sta aspettando un abbinamento.
     * [chiediCodice] riceve il nome del PC e restituisce le 6 cifre scritte, o null se annullano.
     * In caso di errore il tubo resta da chiudere a chi lo ha aperto.
     */
    fun rispondi(
        tubo: TuboAllineamento,
        io: IdentitaDispositivo,
        archivio: ArchivioAbbinamenti,
        sportello: SportelloAbbinamento?,
        chiediCodice: (nomeAltro: String) -> String?,
        random: SecureRandom = SecureRandom(),
    ): CollegamentoRicevuto = registraEsito("risposta") {
        tubo.fissaScadenza(ProtocolloAllineamento.ATTESA_PROVA_MS)
        val salutoByte = tubo.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA)
        val saluto = leggiJson<Saluto>(salutoByte)
        if (saluto.protocollo < ProtocolloAllineamento.VERSIONE_MINIMA) {
            rifiutaRisposta(tubo, MotivoAllineamento.VERSIONE)
            throw ErroreAllineamento(MotivoAllineamento.VERSIONE, versioneAltro = saluto.protocollo)
        }
        try {
            controllaIdentita(saluto.id, saluto.nome)
            if (saluto.id == io.id) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
        } catch (e: ErroreAllineamento) {
            rifiutaRisposta(tubo, e.motivo)
            throw e
        }
        when (saluto.scopo) {
            SCOPO_SESSIONE -> CollegamentoRicevuto.Sessione(SessioneAllineamento.rispondi(tubo, io, saluto, salutoByte, archivio, random))
            SCOPO_ABBINA -> CollegamentoRicevuto.Abbinato(
                AbbinamentoAllineamento.rispondi(tubo, io, saluto, salutoByte, sportello, chiediCodice, archivio, random),
            )
            else -> {
                rifiutaRisposta(tubo, MotivoAllineamento.PROTOCOLLO)
                throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
            }
        }
    }
}
