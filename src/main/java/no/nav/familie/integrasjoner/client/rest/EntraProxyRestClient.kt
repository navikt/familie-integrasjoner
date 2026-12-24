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
    @param:Value("\${ENTRA_PROXY_URL}") private val baseUri: URI,
    @Value("\${ENTRA_PROXY_SCOPE}") scope: String,
    entraIDRestClientFactory: EntraIDRestClientFactory,
) {
    private val restClient = entraIDRestClientFactory.lagHybridRestKlient(scope) { SikkerhetsContext.hentJwt().tokenValue }

    fun hentSaksbehandler(navIdent: String): Saksbehandler {
        val kilde = "entra-proxy.saksbehandler"
        val ansatt =
            hent<Ansatt>(kilde, navIdent)
                ?: throw OppslagException(
                    message = "Saksbehandler ikke funnet",
                    kilde = kilde,
                    level = OppslagException.Level.MEDIUM,
                    httpStatus = HttpStatus.NOT_FOUND,
                )
        return Saksbehandler(
            navIdent = ansatt.navIdent,
            fornavn = ansatt.fornavn ?: throw ugyldigSvar(kilde),
            etternavn = ansatt.etternavn ?: throw ugyldigSvar(kilde),
            enhet = ansatt.enhet.enhetnummer,
            enhetsnavn = ansatt.enhet.navn,
        )
    }

    fun hentGruppeneTilSaksbehandler(navIdent: String): SaksbehandlerGrupper {
        val kilde = "entra-proxy.grupper"
        val grupper = hent<List<Gruppe?>>(kilde, navIdent, "tilganger") ?: throw ugyldigSvar(kilde)
        return SaksbehandlerGrupper(
            value =
                grupper.map { gruppe ->
                    val gruppeId = gruppe?.gruppeId ?: throw ugyldigSvar(kilde)
                    SaksbehandlerGruppe(id = gruppeId.toString(), displayName = gruppe.rolle)
                },
        )
    }

    private inline fun <reified T : Any> hent(
        kilde: String,
        navIdent: String,
        vararg segmenter: String,
    ): T? =
        try {
            val uriMal =
                UriComponentsBuilder
                    .fromUri(baseUri)
                    .pathSegment("api", "v1", "ansatt", *segmenter, "{navIdent}")
                    .build()
                    .toUriString()
            restClient
                .get()
                .uri(uriMal, navIdent)
                .retrieve()
                .onStatus(HttpStatusCode::isError) { _, response ->
                    val status = response.statusCode
                    // Avvisning av klientens token er ikke en avvisning av innringeren.
                    val httpStatus =
                        when (status.value()) {
                            401, 403 -> HttpStatus.BAD_GATEWAY
                            else -> status
                        }
                    throw OppslagException(
                        message = "Oppslag mot Entra-proxy feilet (HTTP ${status.value()})",
                        kilde = kilde,
                        level = OppslagException.Level.MEDIUM,
                        httpStatus = httpStatus,
                    )
                }.body<T>()
        } catch (e: OppslagException) {
            throw e
        } catch (e: Exception) {
            // Ressurs kan serialisere stacktracen. Ikke ta med originalfeilen eller svarinnholdet.
            throw OppslagException(
                message = "Oppslag mot Entra-proxy feilet (${e.javaClass.simpleName})",
                kilde = kilde,
                level = OppslagException.Level.MEDIUM,
            )
        }

    private fun ugyldigSvar(kilde: String) =
        OppslagException(
            message = "Entra-proxy returnerte et ufullstendig svar",
            kilde = kilde,
            level = OppslagException.Level.MEDIUM,
        )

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
