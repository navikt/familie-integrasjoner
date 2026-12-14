package no.nav.familie.integrasjoner.saksbehandler

import no.nav.familie.integrasjoner.client.rest.AzureGraphRestClient
import no.nav.familie.integrasjoner.client.rest.EntraProxyRestClient
import no.nav.familie.integrasjoner.config.featureToggle.FeatureToggle.SAKSBEHANDLER_VIA_ENTRA_PROXY
import no.nav.familie.integrasjoner.config.featureToggle.FeatureToggleService
import no.nav.familie.integrasjoner.felles.OppslagException
import no.nav.familie.kontrakter.felles.saksbehandler.Saksbehandler
import no.nav.familie.kontrakter.felles.saksbehandler.SaksbehandlerGrupper
import org.springframework.core.env.Environment
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class SaksbehandlerService(
    private val azureGraphRestClient: AzureGraphRestClient,
    private val entraProxyRestClient: EntraProxyRestClient,
    private val featureToggleService: FeatureToggleService,
    private val environment: Environment,
) {
    private val lengdeNavIdent = 7

    fun hentSaksbehandler(id: String): Saksbehandler {
        // TODO: Midlertidig for å få ut funksjonalitet. Fjern når ba-sak-e2e fases ut.
        if (erE2e()) {
            return Saksbehandler(
                navIdent = id,
                fornavn = "Mocka",
                etternavn = "Saksbehandler",
                enhet = "4408",
                enhetsnavn = "NAV ARBEID OG YTELSER SKIEN",
            )
        }

        if (id == ID_VEDTAKSLØSNINGEN) {
            return Saksbehandler(
                navIdent = ID_VEDTAKSLØSNINGEN,
                fornavn = "Vedtaksløsning",
                etternavn = "Nav",
                enhet = "9999",
            )
        }

        if (brukerEntraProxy()) {
            return entraProxyRestClient.hentSaksbehandler(validerNavIdent(id))
        }

        val azureAdBruker =
            if (id.length == lengdeNavIdent) {
                val azureAdBrukere = azureGraphRestClient.finnSaksbehandler(id)

                if (azureAdBrukere.value.size != 1) {
                    error("Feil ved søk. Oppslag på navIdent $id returnerte ${azureAdBrukere.value.size} forekomster.")
                }
                azureAdBrukere.value.first()
            } else {
                azureGraphRestClient.hentSaksbehandler(id)
            }

        return Saksbehandler(
            navIdent = azureAdBruker.onPremisesSamAccountName,
            fornavn = azureAdBruker.givenName,
            etternavn = azureAdBruker.surname,
            enhet = azureAdBruker.streetAddress,
            enhetsnavn = azureAdBruker.city,
        )
    }

    fun hentGruppeneTilSaksbehandler(id: String): SaksbehandlerGrupper {
        if (brukerEntraProxy()) {
            return entraProxyRestClient.hentGruppeneTilSaksbehandler(validerNavIdent(id))
        }

        val azureIdPåBruker =
            if (id.length == lengdeNavIdent) {
                val azureAdBrukere = azureGraphRestClient.finnSaksbehandler(id)
                azureAdBrukere.value
                    .first()
                    .id
                    .toString()
            } else {
                id
            }

        val gruppeneTilSaksbehandler = azureGraphRestClient.hentGruppeneTilSaksbehandler(azureIdPåBruker)

        return gruppeneTilSaksbehandler
    }

    fun hentNavIdent(saksbehandlerId: String): String =
        if (saksbehandlerId.length == lengdeNavIdent) {
            if (!erE2e() && brukerEntraProxy()) validerNavIdent(saksbehandlerId) else saksbehandlerId
        } else {
            hentSaksbehandler(saksbehandlerId).navIdent
        }

    private fun brukerEntraProxy(): Boolean = featureToggleService.isEnabled(SAKSBEHANDLER_VIA_ENTRA_PROXY)

    private fun erE2e(): Boolean = environment.activeProfiles.any { it == "e2e" }

    private fun validerNavIdent(id: String): String =
        id.takeIf(NAV_IDENT_MØNSTER::matches)
            ?: throw OppslagException("Oppslaget krever en gyldig Nav-ident", "entra-proxy.nav-ident", OppslagException.Level.LAV, HttpStatus.BAD_REQUEST)

    companion object {
        const val ID_VEDTAKSLØSNINGEN = "VL"

        private val NAV_IDENT_MØNSTER = Regex("[A-Za-z][0-9]{6}")
    }
}
