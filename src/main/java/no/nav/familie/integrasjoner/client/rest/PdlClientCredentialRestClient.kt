package no.nav.familie.integrasjoner.client.rest

import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.integrasjoner.config.lagJettyHttpClient
import no.nav.familie.integrasjoner.config.medTimeout
import no.nav.familie.integrasjoner.felles.OppslagException
import no.nav.familie.integrasjoner.felles.UriUtil
import no.nav.familie.integrasjoner.felles.graphqlQuery
import no.nav.familie.integrasjoner.personopplysning.PdlRequestException
import no.nav.familie.integrasjoner.personopplysning.internal.PdlBolkResponse
import no.nav.familie.integrasjoner.personopplysning.internal.PdlPersonBolkRequest
import no.nav.familie.integrasjoner.personopplysning.internal.PdlPersonBolkRequestVariables
import no.nav.familie.integrasjoner.personopplysning.internal.PdlPersonMedRelasjonerOgAdressebeskyttelse
import no.nav.familie.kontrakter.felles.Tema
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.web.client.body
import java.net.URI
import java.time.Duration

/**
 * hentPersonBolk støtter ikke on-behalf-of token,
 * denne burde kun brukes for oppslag, og ikke for utlevering av data fra tjenesten
 */
@Service
class PdlClientCredentialRestClient(
    @Value("\${PDL_URL}") pdlBaseUrl: URI,
    @Value("\${PDL_SCOPE}") scope: String,
    entraIDRestClientFactory: EntraIDRestClientFactory,
) : DisposableBean {
    private val httpClient = lagJettyHttpClient(PDL_TIMEOUT)
    private val restClient =
        entraIDRestClientFactory
            .lagMaskinTilMaskinRestKlient(scope)
            .medTimeout(httpClient, PDL_TIMEOUT)
    private val pdlUri = UriUtil.uri(pdlBaseUrl, PATH_GRAPHQL)
    private val logger = LoggerFactory.getLogger(PdlClientCredentialRestClient::class.java)
    private val secureLogger = LoggerFactory.getLogger("secureLogger")

    override fun destroy() {
        httpClient.stop()
    }

    fun hentPersonMedRelasjonerOgAdressebeskyttelse(
        identer: List<String>,
        tema: Tema,
    ): Map<String, PdlPersonMedRelasjonerOgAdressebeskyttelse> {
        val request =
            PdlPersonBolkRequest(
                variables = PdlPersonBolkRequestVariables(identer),
                query = HENT_PERSON_RELASJONER_ADRESSEBESKYTTELSE,
            )
        val response =
            try {
                restClient
                    .post()
                    .uri(pdlUri)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .header("Tema", tema.name)
                    .header("behandlingsnummer", tema.behandlingsnummer)
                    .body(request)
                    .retrieve()
                    .body<PdlBolkResponse<PdlPersonMedRelasjonerOgAdressebeskyttelse>>()!!
            } catch (e: Exception) {
                throw OppslagException(
                    "Feil ved henting av person med relasjoner og adressebeskyttelse",
                    "pdl.cc.hentPersonMedRelasjonerOgAdressebeskyttelse",
                    OppslagException.Level.MEDIUM,
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    e,
                )
            }

        return feilsjekkOgReturnerData(response)
    }

    private inline fun <reified T : Any> feilsjekkOgReturnerData(pdlResponse: PdlBolkResponse<T>): Map<String, T> {
        if (pdlResponse.data == null) {
            secureLogger.error("Data fra pdl er null ved bolkoppslag av ${T::class} fra PDL: ${pdlResponse.errorMessages()}")
            throw PdlRequestException("Data er null fra PDL -  ${T::class}. Se secure logg for detaljer.")
        }

        val feil =
            pdlResponse.data.personBolk
                .filter { it.code != "ok" }
                .map { it.ident to it.code }
                .toMap()
        if (feil.isNotEmpty()) {
            secureLogger.error("Feil ved henting av ${T::class} fra PDL: $feil")
            throw PdlRequestException("Feil ved henting av ${T::class} fra PDL. Se secure logg for detaljer.")
        }
        if (pdlResponse.harAdvarsel()) {
            logger.warn("Advarsel ved henting av ${T::class} fra PDL. Se securelogs for detaljer.")
            secureLogger.warn("Advarsel ved henting av ${T::class} fra PDL: ${pdlResponse.extensions?.warnings}")
        }
        return pdlResponse.data.personBolk.associateBy({ it.ident }, { it.person!! })
    }

    companion object {
        private val PDL_TIMEOUT = Duration.ofSeconds(60)
        private const val PATH_GRAPHQL = "graphql"
        private val HENT_PERSON_RELASJONER_ADRESSEBESKYTTELSE = graphqlQuery("/pdl/hentpersoner-relasjoner-adressebeskyttelse.graphql")
    }
}
