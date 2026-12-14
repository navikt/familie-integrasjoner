package no.nav.familie.integrasjoner.client.rest

import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.integrasjoner.felles.OppslagException
import no.nav.familie.integrasjoner.sikkerhet.SikkerhetsContext
import no.nav.familie.kontrakter.felles.saksbehandler.Saksbehandler
import no.nav.familie.kontrakter.felles.saksbehandler.SaksbehandlerGruppe
import no.nav.familie.kontrakter.felles.saksbehandler.SaksbehandlerGrupper
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.stereotype.Service
import org.springframework.web.client.body
import org.springframework.web.util.UriComponentsBuilder
import java.net.URI
import java.util.UUID

@Service
class EntraProxyRestClient(
    @Value("\${ENTRA_PROXY_URL}") private val baseUri: URI,
    @Value("\${ENTRA_PROXY_SCOPE}") scope: String,
    entraIDRestClientFactory: EntraIDRestClientFactory,
) {
    private val restClient = entraIDRestClientFactory.lagHybridRestKlient(scope) { SikkerhetsContext.hentJwt().tokenValue }

    fun hentSaksbehandler(navIdent: String): Saksbehandler =
        oppslag("entra-proxy.saksbehandler") {
            val ansatt = hent<Ansatt>(navIdent)
            Saksbehandler(
                navIdent = ansatt.navIdent,
                fornavn = requireNotNull(ansatt.fornavn),
                etternavn = requireNotNull(ansatt.etternavn),
                enhet = ansatt.enhet.enhetnummer,
                enhetsnavn = ansatt.enhet.navn,
            )
        }

    fun hentGruppeneTilSaksbehandler(navIdent: String): SaksbehandlerGrupper =
        oppslag("entra-proxy.grupper") {
            SaksbehandlerGrupper(
                value =
                    hent<List<Gruppe>>(navIdent, "tilganger").map { gruppe ->
                        SaksbehandlerGruppe(id = requireNotNull(gruppe.gruppeId).toString(), displayName = gruppe.rolle)
                    },
            )
        }

    private inline fun <reified T : Any> hent(
        navIdent: String,
        vararg segmenter: String,
    ): T {
        val uriMal =
            UriComponentsBuilder
                .fromUri(baseUri)
                .pathSegment("api", "v1", "ansatt", *segmenter, "{navIdent}")
                .build()
                .toUriString()
        return requireNotNull(
            restClient
                .get()
                .uri(uriMal, navIdent)
                .retrieve()
                .onStatus(HttpStatusCode::isError) { _, response -> throw EntraProxyHttpException(response.statusCode) }
                .body<T>(),
        )
    }

    private inline fun <T> oppslag(
        kilde: String,
        hentOgMap: () -> T,
    ): T =
        try {
            hentOgMap()
        } catch (e: EntraProxyHttpException) {
            // Entra-proxy validerer klientens token, ikke tokenet som kom inn til familie-integrasjoner.
            val httpStatus =
                when (e.status.value()) {
                    401, 403 -> HttpStatus.BAD_GATEWAY
                    else -> e.status
                }
            throw OppslagException(
                message = "Oppslag mot Entra-proxy feilet (HTTP ${e.status.value()})",
                kilde = kilde,
                level = OppslagException.Level.MEDIUM,
                httpStatus = httpStatus,
            )
        } catch (e: Exception) {
            // Ressurs kan serialisere stacktracen. Ikke ta med originalfeilen eller svarinnholdet.
            throw OppslagException(
                message = "Oppslag mot Entra-proxy feilet (${e.javaClass.simpleName})",
                kilde = kilde,
                level = OppslagException.Level.MEDIUM,
            )
        }

    private class EntraProxyHttpException(
        val status: HttpStatusCode,
    ) : RuntimeException()

    private data class Ansatt(
        val navIdent: String,
        val fornavn: String?,
        val etternavn: String?,
        val enhet: Enhet,
    )

    private data class Enhet(
        val enhetnummer: String,
        val navn: String,
    )

    private data class Gruppe(
        val gruppeId: UUID?,
        val rolle: String,
    )
}
