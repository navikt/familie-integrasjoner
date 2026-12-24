package no.nav.familie.integrasjoner.oppgave

import DatoFormat
import com.fasterxml.jackson.annotation.JsonInclude
import no.nav.familie.integrasjoner.client.rest.OppgaveRestClient
import no.nav.familie.integrasjoner.felles.OppslagException
import no.nav.familie.integrasjoner.felles.OppslagException.Level
import no.nav.familie.integrasjoner.saksbehandler.SaksbehandlerService
import no.nav.familie.integrasjoner.sikkerhet.SikkerhetsContext
import no.nav.familie.integrasjoner.sikkerhet.SikkerhetsContext.SYSTEM_FORKORTELSE
import no.nav.familie.kontrakter.felles.oppgave.FinnMappeRequest
import no.nav.familie.kontrakter.felles.oppgave.FinnMappeResponseDto
import no.nav.familie.kontrakter.felles.oppgave.FinnOppgaveRequest
import no.nav.familie.kontrakter.felles.oppgave.FinnOppgaveResponseDto
import no.nav.familie.kontrakter.felles.oppgave.IdentGruppe
import no.nav.familie.kontrakter.felles.oppgave.MappeDto
import no.nav.familie.kontrakter.felles.oppgave.OppdaterOppgaveNokkelordRequest
import no.nav.familie.kontrakter.felles.oppgave.Oppgave
import no.nav.familie.kontrakter.felles.oppgave.OppgaveIdentV2
import no.nav.familie.kontrakter.felles.oppgave.OpprettOppgaveRequest
import no.nav.familie.kontrakter.felles.oppgave.StatusEnum
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.context.annotation.ApplicationScope
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Service
@ApplicationScope
class OppgaveService constructor(
    private val oppgaveRestClient: OppgaveRestClient,
    private val saksbehandlerService: SaksbehandlerService,
) {
    private val logger = LoggerFactory.getLogger(OppgaveService::class.java)
    private val secureLogger = LoggerFactory.getLogger("secureLogger")

    fun finnOppgaver(finnOppgaveRequest: FinnOppgaveRequest): FinnOppgaveResponseDto = oppgaveRestClient.finnOppgaver(finnOppgaveRequest)

    fun hentOppgave(oppgaveId: Long): Oppgave = oppgaveRestClient.finnOppgaveMedId(oppgaveId)

    fun patchOppgave(patchOppgave: Oppgave): Long = oppgaveRestClient.oppdaterOppgave(patchOppgave)?.id!!

    fun oppdaterOppgaveNokkelord(
        oppgaveId: Long,
        request: OppdaterOppgaveNokkelordRequest,
    ) {
        oppgaveRestClient.oppdaterOppgaveNokkelord(oppgaveId, request)
    }

    fun fordelOppgave(
        oppgaveId: Long,
        saksbehandler: String,
        versjon: Int?,
        endretAvSaksbehandler: String?,
    ): Long {
        val oppgave = oppgaveRestClient.finnOppgaveMedId(oppgaveId)

        if (oppgave.status === StatusEnum.FERDIGSTILT) {
            throw OppslagException(
                "Kan ikke fordele oppgave med id $oppgaveId som allerede er ferdigstilt",
                "Oppgave.fordel",
                Level.LAV,
                HttpStatus.BAD_REQUEST,
            )
        }

        if (versjon != null && versjon != oppgave.versjon) {
            throw OppslagException(
                "Kan ikke fordele oppgave med id $oppgaveId fordi det finnes en nyere versjon av oppgaven.",
                "Oppgave.fordel",
                Level.LAV,
                HttpStatus.CONFLICT,
            )
        }
        val oppdatertOppgaveDto =
            if (endretAvSaksbehandler != null) {
                secureLogger.info("Fordeler oppgave med id $oppgaveId til saksbehandler $saksbehandler på vegne av $endretAvSaksbehandler enhet: ${saksbehandlerService.hentSaksbehandler(endretAvSaksbehandler).enhet}")
                secureLogger.info("Oppgave.endretAv ${oppgave.endretAv}")
                oppgave.copy(
                    id = oppgave.id,
                    versjon = versjon ?: oppgave.versjon,
                    tilordnetRessurs = saksbehandler,
                    beskrivelse = lagOppgaveBeskrivelseFordeling(oppgave = oppgave, nySaksbehandlerIdent = saksbehandler),
                    endretAvEnhetsnr = saksbehandlerService.hentSaksbehandler(endretAvSaksbehandler).enhet,
                )
            } else {
                oppgave.copy(
                    id = oppgave.id,
                    versjon = versjon ?: oppgave.versjon,
                    tilordnetRessurs = saksbehandler,
                    beskrivelse = lagOppgaveBeskrivelseFordeling(oppgave = oppgave, nySaksbehandlerIdent = saksbehandler),
                    endretAvEnhetsnr = oppgave.tildeltEnhetsnr,
                )
            }

        oppgaveRestClient.oppdaterOppgave(oppdatertOppgaveDto)

        return oppgaveId
    }

    fun tilbakestillFordelingPåOppgave(
        oppgaveId: Long,
        versjon: Int?,
    ): Long {
        val oppgave = oppgaveRestClient.finnOppgaveMedId(oppgaveId)

        if (oppgave.status === StatusEnum.FERDIGSTILT) {
            throw OppslagException(
                "Kan ikke tilbakestille fordeling på oppgave med id $oppgaveId som allerede er ferdigstilt",
                "Oppgave.tilbakestill",
                Level.LAV,
                HttpStatus.BAD_REQUEST,
            )
        }

        if (versjon != null && versjon != oppgave.versjon) {
            throw OppslagException(
                "Kan ikke fordele oppgave med id $oppgaveId fordi det finnes en nyere versjon av oppgaven.",
                "Oppgave.fordel",
                Level.LAV,
                HttpStatus.CONFLICT,
            )
        }

        val endretAvEnhetsnr = hentEnhetSomHarEndretOppgave()

        val oppdatertOppgaveDto =
            oppgave.copy(
                id = oppgave.id,
                versjon = versjon ?: oppgave.versjon,
                tilordnetRessurs = "",
                beskrivelse = lagOppgaveBeskrivelseFordeling(oppgave = oppgave),
                endretAvEnhetsnr = endretAvEnhetsnr ?: oppgave.endretAvEnhetsnr,
            )
        oppgaveRestClient.oppdaterOppgave(oppdatertOppgaveDto)

        return oppgaveId
    }

    private fun lagOppgaveBeskrivelseFordeling(
        oppgave: Oppgave,
        nySaksbehandlerIdent: String? = null,
    ): String {
        val innloggetSaksbehandlerIdent = SikkerhetsContext.hentSaksbehandlerEllerSystembruker()
        val saksbehandlerNavn = SikkerhetsContext.hentSaksbehandlerNavn(strict = false)

        val formatertDato = LocalDateTime.now().format(DatoFormat.GOSYS_DATE_TIME)

        val prefix = "--- $formatertDato $saksbehandlerNavn ($innloggetSaksbehandlerIdent) ---\n"
        val endring = "Oppgave er flyttet fra ${oppgave.tilordnetRessurs ?: "<ingen>"} til ${nySaksbehandlerIdent ?: "<ingen>"}"

        val nåværendeBeskrivelse =
            if (oppgave.beskrivelse != null) {
                "\n\n${oppgave.beskrivelse}"
            } else {
                ""
            }

        return prefix + endring + nåværendeBeskrivelse
    }

    fun opprettOppgave(request: OpprettOppgaveRequest): Long {
        val oppgave =
            Oppgave(
                aktoerId = if (erAktørId(request.ident)) request.ident!!.ident else null,
                personident = if (erPersonident(request.ident)) request.ident!!.ident else null,
                orgnr = if (request.ident?.gruppe == IdentGruppe.ORGNR) request.ident!!.ident else null,
                samhandlernr = if (request.ident?.gruppe == IdentGruppe.SAMHANDLERNR) request.ident!!.ident else null,
                saksreferanse = request.saksId,
                journalpostId = request.journalpostId,
                prioritet = request.prioritet,
                tema = request.tema,
                tildeltEnhetsnr = request.enhetsnummer,
                behandlingstema = request.behandlingstema,
                fristFerdigstillelse = request.fristFerdigstillelse.format(DateTimeFormatter.ISO_DATE),
                aktivDato = request.aktivFra.format(DateTimeFormatter.ISO_DATE),
                oppgavetype = request.oppgavetype.value,
                beskrivelse = request.beskrivelse,
                behandlingstype = request.behandlingstype,
                tilordnetRessurs = request.tilordnetRessurs?.let { saksbehandlerService.hentNavIdent(it) },
                behandlesAvApplikasjon = request.behandlesAvApplikasjon,
                mappeId = request.mappeId,
            )

        return oppgaveRestClient.opprettOppgave(oppgave)
    }

    fun ferdigstill(
        oppgaveId: Long,
        versjon: Int?,
    ) {
        val oppgave = oppgaveRestClient.finnOppgaveMedId(oppgaveId)

        validerVersjon(versjon, oppgave)

        when (oppgave.status) {
            StatusEnum.OPPRETTET, StatusEnum.AAPNET, StatusEnum.UNDER_BEHANDLING -> {
                val endretAvEnhetsnr = hentEnhetSomHarEndretOppgave()

                val patchOppgaveDto =
                    oppgave.copy(
                        id = oppgave.id,
                        versjon = versjon ?: oppgave.versjon,
                        status = StatusEnum.FERDIGSTILT,
                        endretAvEnhetsnr = endretAvEnhetsnr ?: oppgave.endretAvEnhetsnr,
                    )
                oppgaveRestClient.oppdaterOppgave(patchOppgaveDto)
            }

            StatusEnum.FERDIGSTILT -> {
                logger.info("Oppgave er allerede ferdigstilt. oppgaveId=$oppgaveId")
            }

            StatusEnum.FEILREGISTRERT -> {
                throw OppslagException(
                    "Oppgave har status feilregistrert og kan ikke oppdateres. " +
                        "oppgaveId=$oppgaveId",
                    "Oppgave.ferdigstill",
                    Level.MEDIUM,
                    HttpStatus.BAD_REQUEST,
                )
            }

            null -> {
                throw OppslagException(
                    "Oppgave har ingen status og kan ikke oppdateres. " +
                        "oppgaveId=$oppgaveId",
                    "Oppgave.ferdigstill",
                    Level.MEDIUM,
                    HttpStatus.BAD_REQUEST,
                )
            }
        }
    }

    private fun validerVersjon(
        versjon: Int?,
        oppgave: Oppgave,
    ) {
        if (versjon != null && versjon != oppgave.versjon) {
            throw OppslagException(
                "Oppgave har har feil versjon og kan ikke ferdigstilles. " +
                    "oppgaveId=${oppgave.id}",
                "Oppgave.ferdigstill",
                Level.LAV,
                HttpStatus.CONFLICT,
            )
        }
    }

    private fun erPersonident(oppgaveIdent: OppgaveIdentV2?) = oppgaveIdent?.gruppe == IdentGruppe.FOLKEREGISTERIDENT

    private fun erAktørId(oppgaveIdent: OppgaveIdentV2?) = oppgaveIdent?.gruppe == IdentGruppe.AKTOERID

    fun finnMapper(finnMappeRequest: FinnMappeRequest): FinnMappeResponseDto {
        val mappeRespons = oppgaveRestClient.finnMapper(finnMappeRequest)
        if (mappeRespons.antallTreffTotalt > mappeRespons.mapper.size) {
            logger.error(
                "Det finnes flere mapper (${mappeRespons.antallTreffTotalt}) " +
                    "enn vi har hentet ut (${mappeRespons.mapper.size}). Sjekk limit. ",
            )
        }
        return mappeRespons.mapperUtenTema()
    }

    fun finnMapper(enhetNr: String): List<MappeDto> {
        val finnMappeRequest = FinnMappeRequest(enhetsnr = enhetNr, limit = 1000)
        return finnMapper(finnMappeRequest).mapper
    }

    fun tilordneEnhetOgNullstillTilordnetRessurs(
        oppgaveId: Long,
        enhet: String,
        fjernMappeFraOppgave: Boolean,
        nullstillTilordnetRessurs: Boolean,
        versjon: Int?,
        nyMappeId: Long?,
    ) {
        val oppgave = oppgaveRestClient.finnOppgaveMedId(oppgaveId)

        val mappeId =
            when {
                nyMappeId != null -> nyMappeId
                fjernMappeFraOppgave -> null
                else -> oppgave.mappeId
            }

        val endretAvEnhetsnr = hentEnhetSomHarEndretOppgave()

        val tilordnetRessurs = if (nullstillTilordnetRessurs) null else oppgave.tilordnetRessurs
        oppgaveRestClient.oppdaterEnhetOgTilordnetRessurs(
            OppgaveByttEnhetOgTilordnetRessurs(
                id = oppgaveId,
                tildeltEnhetsnr = enhet,
                versjon = versjon ?: oppgave.versjon!!,
                mappeId = mappeId,
                tilordnetRessurs = tilordnetRessurs,
                endretAvEnhetsnr = endretAvEnhetsnr ?: oppgave.endretAvEnhetsnr,
            ),
        )
    }

    private fun hentEnhetSomHarEndretOppgave() =
        SikkerhetsContext.hentSaksbehandlerEllerSystembruker().takeIf { it != SYSTEM_FORKORTELSE }?.let {
            saksbehandlerService.hentSaksbehandler(it).enhet
        }
}

data class OppgaveByttEnhetOgTilordnetRessurs(
    val id: Long,
    val tildeltEnhetsnr: String,
    val versjon: Int,
    @param:JsonInclude(JsonInclude.Include.ALWAYS) val mappeId: Long? = null,
    @param:JsonInclude(JsonInclude.Include.ALWAYS) val tilordnetRessurs: String? = null,
    val endretAvEnhetsnr: String?,
)

/**
 * Vil filtrere bort mapper med tema siden disse er spesifikke for andre ytelser enn våre (f.eks Pensjon og Bidrag)
 **/
private fun FinnMappeResponseDto.mapperUtenTema(): FinnMappeResponseDto {
    val mapperUtenTema = this.mapper.filter { it.tema.isNullOrBlank() }
    return this.copy(mapper = mapperUtenTema, antallTreffTotalt = mapperUtenTema.size)
}
