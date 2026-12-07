package no.nav.familie.integrasjoner.client.rest

import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.integrasjoner.config.FssRestClientTimeout
import no.nav.familie.integrasjoner.felles.OppslagException
import no.nav.familie.integrasjoner.førstesidegenerator.domene.PostFørstesideRequest
import no.nav.familie.integrasjoner.førstesidegenerator.domene.PostFørstesideResponse
import no.nav.familie.integrasjoner.sikkerhet.SikkerhetsContext
import no.nav.familie.log.mdc.MDCConstants
import org.slf4j.MDC
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpStatusCodeException
import org.springframework.web.client.body
import org.springframework.web.util.UriComponentsBuilder
import java.net.URI

@Component
class FørstesidegeneratorClient(
    @Value("\${FORSTESIDEGENERATOR_URL}") private val førstesidegeneratorURI: URI,
    @Value("\${FORSTESIDEGENERATOR_SCOPE}") scope: String,
    entraIDRestClientFactory: EntraIDRestClientFactory,
    fssRestClientTimeout: FssRestClientTimeout,
) {
    private val restClient =
        fssRestClientTimeout.medTimeout(
            entraIDRestClientFactory.lagHybridRestKlient(scope) { SikkerhetsContext.hentJwt().tokenValue },
        )

    fun genererFørsteside(dto: PostFørstesideRequest): PostFørstesideResponse {
        val uri =
            UriComponentsBuilder
                .fromUri(førstesidegeneratorURI)
                .path(PATH_GENERER)
                .build()
                .toUri()
        return Result
            .runCatching {
                restClient
                    .post()
                    .uri(uri)
                    .header(X_CORRELATION_ID, MDC.get(MDCConstants.MDC_CALL_ID))
                    .header(NAV_CONSUMER_ID, "familie-integrasjoner")
                    .body(dto)
                    .retrieve()
                    .body<PostFørstesideResponse>()!!
            }.onFailure {
                var feilmelding = "Feil ved oppretting av førsteside for ${dto.førstesidetype}."
                if (it is HttpStatusCodeException) {
                    feilmelding += " Response fra førstesidegenerator = ${it.responseBodyAsString}"
                }

                throw OppslagException(
                    feilmelding,
                    "forstesidegenerator.genererForsteside",
                    OppslagException.Level.MEDIUM,
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    it,
                )
            }.getOrThrow()
    }

    companion object {
        private const val PATH_GENERER = "/api/foerstesidegenerator/v1/foersteside"
        private const val X_CORRELATION_ID = "X-Correlation-ID"
        private const val NAV_CONSUMER_ID = "Nav-Consumer-Id"
    }
}
