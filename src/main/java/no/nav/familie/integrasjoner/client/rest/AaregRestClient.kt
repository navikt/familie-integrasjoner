package no.nav.familie.integrasjoner.client.rest

import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.integrasjoner.aareg.domene.Arbeidsforhold
import no.nav.familie.integrasjoner.config.FssRestClientTimeout
import no.nav.familie.integrasjoner.felles.OppslagException
import no.nav.familie.integrasjoner.sikkerhet.SikkerhetsContext
import no.nav.familie.log.NavHttpHeaders
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpStatusCodeException
import org.springframework.web.client.RestClientException
import org.springframework.web.client.body
import org.springframework.web.util.UriComponentsBuilder
import java.net.URI
import java.time.LocalDate

@Component
class AaregRestClient(
    @Value("\${AAREG_URL}") private val aaregUrl: URI,
    @Value("\${AAREG_SCOPE}") scope: String,
    entraIDRestClientFactory: EntraIDRestClientFactory,
    fssRestClientTimeout: FssRestClientTimeout,
) {
    private val restClient =
        fssRestClientTimeout.medTimeout(
            entraIDRestClientFactory.lagHybridRestKlient(scope) { SikkerhetsContext.hentJwt().tokenValue },
        )

    fun hentArbeidsforhold(
        personIdent: String,
        ansettelsesperiodeFom: LocalDate,
        ansettelsesperiodeTom: LocalDate? = null,
    ): List<Arbeidsforhold> {
        val uri =
            UriComponentsBuilder
                .fromUri(aaregUrl)
                .path(PATH_ARBEIDSFORHOLD)
                .queryParam("sporingsinformasjon", "false")
                .queryParam("ansettelsesperiodeFom", ansettelsesperiodeFom.toString())
                .queryParam("ansettelsesperiodeTom", ansettelsesperiodeTom?.toString() ?: "")
                .queryParam("historikk", "true")
                .build()
                .toUri()

        return try {
            restClient
                .get()
                .uri(uri)
                .header(NavHttpHeaders.NAV_PERSONIDENT.asString(), personIdent)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .retrieve()
                .body<List<Arbeidsforhold>>()!!
        } catch (e: RestClientException) {
            var feilmelding = "Feil ved oppslag av arbeidsforhold."
            if (e is HttpStatusCodeException && e.responseBodyAsString.isNotEmpty()) {
                feilmelding += " Response fra aareg = ${e.responseBodyAsString}"
            }
            throw OppslagException(
                feilmelding,
                "aareg.hentArbeidsforhold",
                OppslagException.Level.MEDIUM,
                HttpStatus.INTERNAL_SERVER_ERROR,
                e,
                "Kan ikke hente arbeidsforhold for $personIdent",
            )
        }
    }

    companion object {
        private const val PATH_ARBEIDSFORHOLD = "/v1/arbeidstaker/arbeidsforhold"
    }
}
