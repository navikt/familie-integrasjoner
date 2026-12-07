package no.nav.familie.integrasjoner.client.rest

import io.micrometer.core.instrument.Metrics
import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.integrasjoner.client.QueryParamUtil.toQueryParams
import no.nav.familie.integrasjoner.config.FssRestClientTimeout
import no.nav.familie.integrasjoner.felles.OppslagException
import no.nav.familie.integrasjoner.oppgave.OppgaveByttEnhetOgTilordnetRessurs
import no.nav.familie.integrasjoner.oppgave.domene.LIMIT_MOT_OPPGAVE
import no.nav.familie.integrasjoner.oppgave.domene.OppgaveRequest
import no.nav.familie.integrasjoner.oppgave.domene.toDto
import no.nav.familie.integrasjoner.sikkerhet.SikkerhetsContext
import no.nav.familie.kontrakter.felles.Tema
import no.nav.familie.kontrakter.felles.oppgave.FinnMappeRequest
import no.nav.familie.kontrakter.felles.oppgave.FinnMappeResponseDto
import no.nav.familie.kontrakter.felles.oppgave.FinnOppgaveRequest
import no.nav.familie.kontrakter.felles.oppgave.FinnOppgaveResponseDto
import no.nav.familie.kontrakter.felles.oppgave.OppdaterOppgaveNokkelordRequest
import no.nav.familie.kontrakter.felles.oppgave.Oppgave
import no.nav.familie.log.mdc.MDCConstants
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpStatusCodeException
import org.springframework.web.client.RestClientException
import org.springframework.web.client.body
import org.springframework.web.util.UriComponentsBuilder
import java.net.URI
import kotlin.math.min

@Component
class OppgaveRestClient(
    @Value("\${OPPGAVE_URL}") private val oppgaveBaseUrl: URI,
    @Value("\${OPPGAVE_SCOPE}") scope: String,
    entraIDRestClientFactory: EntraIDRestClientFactory,
    fssRestClientTimeout: FssRestClientTimeout,
) {
    private val restClient =
        fssRestClientTimeout.medTimeout(
            entraIDRestClientFactory.lagHybridRestKlient(scope) { SikkerhetsContext.hentJwt().tokenValue },
        )
    private val returnerteIngenOppgaver = Metrics.counter("oppslag.oppgave.response", "antall.oppgaver", "ingen")
    private val returnerteMerEnnEnOppgave = Metrics.counter("oppslag.oppgave.response", "antall.oppgaver", "flerEnnEn")

    private val logger = LoggerFactory.getLogger(OppgaveRestClient::class.java)

    fun finnÅpenBehandleSakOppgave(request: Oppgave): Oppgave {
        request.takeUnless { it.aktoerId == null } ?: error("Finner ikke aktør id på request")
        request.takeUnless {
            it.journalpostId == null
        } ?: error("Finner ikke journalpost id på request")

        val requestUrl =
            lagRequestUrlMed(
                request.aktoerId!!,
                request.journalpostId!!,
                request.tema?.name ?: KONTANTSTØTTE_TEMA.name,
            )
        return requestOppgaveJson(requestUrl)
    }

    fun finnOppgaveMedId(oppgaveId: Long): Oppgave =
        try {
            restClient
                .get()
                .uri(requestUrl(oppgaveId))
                .header(X_CORRELATION_ID, MDC.get(MDCConstants.MDC_CALL_ID))
                .retrieve()
                .body<Oppgave>()!!
        } catch (e: HttpClientErrorException) {
            if (e.statusCode == HttpStatus.FORBIDDEN) {
                throw OppslagException(
                    "Ikke tilgang til oppgave med id $oppgaveId",
                    "oppgave.finnOppgaveMedId",
                    OppslagException.Level.LAV,
                    HttpStatus.FORBIDDEN,
                    e,
                )
            } else {
                throw e
            }
        }

    fun buildOppgaveRequestUri(oppgaveRequest: OppgaveRequest): URI =
        UriComponentsBuilder
            .fromUri(oppgaveBaseUrl)
            .path(PATH_OPPGAVE)
            .queryParams(toQueryParams(oppgaveRequest))
            .build()
            .toUri()

    fun buildMappeRequestUri(mappeRequest: FinnMappeRequest) =
        UriComponentsBuilder
            .fromUri(oppgaveBaseUrl)
            .path(PATH_MAPPE)
            .queryParams(toQueryParams(mappeRequest))
            .build()
            .toUri()

    fun finnOppgaver(finnOppgaveRequest: FinnOppgaveRequest): FinnOppgaveResponseDto {
        val oppgaveRequest = finnOppgaveRequest.toDto()
        var offset = oppgaveRequest.offset

        val oppgaverOgAntall =
            restClient
                .get()
                .uri(buildOppgaveRequestUri(oppgaveRequest))
                .header(X_CORRELATION_ID, MDC.get(MDCConstants.MDC_CALL_ID))
                .retrieve()
                .body<FinnOppgaveResponseDto>()!!
        val oppgaver: MutableList<Oppgave> = oppgaverOgAntall.oppgaver.toMutableList()
        val grense =
            if (finnOppgaveRequest.limit == null) {
                oppgaverOgAntall.antallTreffTotalt
            } else {
                oppgaveRequest.offset + finnOppgaveRequest.limit!!
            }
        offset += LIMIT_MOT_OPPGAVE

        while (offset < grense) {
            val nyeOppgaver =
                restClient
                    .get()
                    .uri(
                        buildOppgaveRequestUri(
                            oppgaveRequest.copy(
                                offset = offset,
                                limit = min(grense - offset, LIMIT_MOT_OPPGAVE),
                            ),
                        ),
                    ).header(X_CORRELATION_ID, MDC.get(MDCConstants.MDC_CALL_ID))
                    .retrieve()
                    .body<FinnOppgaveResponseDto>()!!
            oppgaver.addAll(nyeOppgaver.oppgaver)
            offset += LIMIT_MOT_OPPGAVE
        }

        return FinnOppgaveResponseDto(oppgaverOgAntall.antallTreffTotalt, oppgaver)
    }

    fun finnMapper(finnMappeRequest: FinnMappeRequest): FinnMappeResponseDto =
        restClient
            .get()
            .uri(buildMappeRequestUri(finnMappeRequest))
            .header(X_CORRELATION_ID, MDC.get(MDCConstants.MDC_CALL_ID))
            .retrieve()
            .body<FinnMappeResponseDto>()!!

    fun oppdaterOppgave(patchDto: Oppgave): Oppgave? =
        Result
            .runCatching {
                restClient
                    .patch()
                    .uri(requestUrl(patchDto.id ?: error("Kan ikke finne oppgaveId på oppgaven")))
                    .header(X_CORRELATION_ID, MDC.get(MDCConstants.MDC_CALL_ID))
                    .body(patchDto)
                    .retrieve()
                    .body<Oppgave>()!!
            }.fold(
                onSuccess = { it },
                onFailure = {
                    var feilmelding = "Feil ved oppdatering av oppgave for ${patchDto.id}."
                    if (it is HttpStatusCodeException) {
                        feilmelding += " Response fra oppgave = ${it.responseBodyAsString}"

                        if (it.statusCode == HttpStatus.CONFLICT) {
                            throw OppslagException(
                                feilmelding,
                                "oppgave.oppdaterOppgave",
                                OppslagException.Level.LAV,
                                HttpStatus.CONFLICT,
                                it,
                            )
                        }
                    }

                    throw OppslagException(
                        feilmelding,
                        "oppgave.oppdaterOppgave",
                        OppslagException.Level.KRITISK,
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        it,
                    )
                },
            )

    fun oppdaterOppgaveNokkelord(
        oppgaveId: Long,
        request: OppdaterOppgaveNokkelordRequest,
    ) {
        try {
            val uri =
                UriComponentsBuilder
                    .fromUri(oppgaveBaseUrl)
                    .path("/api/v2/oppgaver/{oppgaveId}")
                    .buildAndExpand(oppgaveId)
                    .toUri()

            restClient
                .patch()
                .uri(uri)
                .header(X_CORRELATION_ID, MDC.get(MDCConstants.MDC_CALL_ID))
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .toBodilessEntity()
        } catch (e: RestClientException) {
            var feilmelding = "Feil ved oppdatering av nøkkelord for oppgave $oppgaveId."
            if (e is HttpStatusCodeException) {
                feilmelding += " Response fra oppgave = ${e.responseBodyAsString}"
            }
            val versjonskonflikt = e is HttpStatusCodeException && e.statusCode == HttpStatus.CONFLICT
            throw OppslagException(
                feilmelding,
                "oppgave.oppdaterOppgaveNokkelord",
                if (versjonskonflikt) OppslagException.Level.LAV else OppslagException.Level.KRITISK,
                if (versjonskonflikt) HttpStatus.CONFLICT else HttpStatus.INTERNAL_SERVER_ERROR,
                e,
            )
        }
    }

    fun oppdaterEnhetOgTilordnetRessurs(byttEnhetOgTilordnetRessursPatch: OppgaveByttEnhetOgTilordnetRessurs): Oppgave? =
        Result
            .runCatching {
                restClient
                    .patch()
                    .uri(requestUrl(byttEnhetOgTilordnetRessursPatch.id))
                    .header(X_CORRELATION_ID, MDC.get(MDCConstants.MDC_CALL_ID))
                    .body(byttEnhetOgTilordnetRessursPatch)
                    .retrieve()
                    .body<Oppgave>()!!
            }.fold(
                onSuccess = { it },
                onFailure = {
                    var feilmelding = "Feil ved bytte av enhet for oppgave for ${byttEnhetOgTilordnetRessursPatch.id}."
                    if (it is HttpStatusCodeException) {
                        feilmelding += " Response fra oppgave = ${it.responseBodyAsString}"
                    }

                    throw OppslagException(
                        feilmelding,
                        "oppgave.byttEnhet",
                        OppslagException.Level.MEDIUM,
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        it,
                    )
                },
            )

    fun opprettOppgave(dto: Oppgave): Long {
        val uri =
            UriComponentsBuilder
                .fromUri(oppgaveBaseUrl)
                .path(PATH_OPPGAVE)
                .build()
                .toUri()
        return Result
            .runCatching {
                restClient
                    .post()
                    .uri(uri)
                    .header(X_CORRELATION_ID, MDC.get(MDCConstants.MDC_CALL_ID))
                    .body(dto)
                    .retrieve()
                    .body<Oppgave>()!!
            }.map { it.id ?: error("Kan ikke finne oppgaveId på oppgaven $it") }
            .onFailure {
                var feilmelding = "Feil ved oppretting av oppgave for ${dto.aktoerId?.let { it } ?: dto.personident}."
                if (it is HttpStatusCodeException) {
                    feilmelding += " Response fra oppgave = ${it.responseBodyAsString}"
                }

                throw OppslagException(
                    feilmelding,
                    "oppgave.opprettOppgave",
                    OppslagException.Level.MEDIUM,
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    it,
                )
            }.getOrThrow()
    }

    private fun lagRequestUrlMed(
        aktoerId: String,
        journalpostId: String,
        tema: String,
    ): URI =
        UriComponentsBuilder
            .fromUri(oppgaveBaseUrl)
            .path(PATH_OPPGAVE)
            .queryParam("aktoerId", aktoerId)
            .queryParam("tema", tema)
            .queryParam("oppgavetype", OPPGAVE_TYPE)
            .queryParam("journalpostId", journalpostId)
            .queryParam("statuskategori", "AAPEN")
            .build()
            .toUri()

    private fun requestUrl(oppgaveId: Long): URI =
        UriComponentsBuilder
            .fromUri(oppgaveBaseUrl)
            .path(PATH_OPPGAVE)
            .pathSegment(oppgaveId.toString())
            .build()
            .toUri()

    private fun requestOppgaveJson(requestUrl: URI): Oppgave {
        val finnOppgaveResponseDto =
            restClient
                .get()
                .uri(requestUrl)
                .header(X_CORRELATION_ID, MDC.get(MDCConstants.MDC_CALL_ID))
                .retrieve()
                .body<FinnOppgaveResponseDto>()!!
        if (finnOppgaveResponseDto.oppgaver.isEmpty()) {
            returnerteIngenOppgaver.increment()
            throw OppslagException(
                "Ingen oppgaver funnet for $requestUrl",
                "oppgave.finnAapenOppgave",
                OppslagException.Level.MEDIUM,
                HttpStatus.NOT_FOUND,
            )
        }
        if (finnOppgaveResponseDto.oppgaver.size > 1) {
            returnerteMerEnnEnOppgave.increment()
            logger.warn("Returnerte mer enn 1 oppgave, antall: ${finnOppgaveResponseDto.oppgaver.size}, oppgave: $requestUrl")
        }
        return finnOppgaveResponseDto.oppgaver[0]
    }

    companion object {
        private const val PATH_OPPGAVE = "/api/v1/oppgaver"
        private const val PATH_MAPPE = "/api/v1/mapper"
        private val KONTANTSTØTTE_TEMA = Tema.KON
        private const val OPPGAVE_TYPE = "BEH_SAK"
        private const val X_CORRELATION_ID = "X-Correlation-ID"
    }
}
