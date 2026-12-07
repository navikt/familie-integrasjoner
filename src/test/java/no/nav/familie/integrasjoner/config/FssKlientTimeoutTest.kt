package no.nav.familie.integrasjoner.config

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.integrasjoner.arbeidsfordeling.ArbeidsfordelingRestClient
import no.nav.familie.integrasjoner.client.rest.AaregRestClient
import no.nav.familie.integrasjoner.client.rest.ArbeidOgInntektClient
import no.nav.familie.integrasjoner.client.rest.DokarkivLogiskVedleggRestClient
import no.nav.familie.integrasjoner.client.rest.DokdistRestClient
import no.nav.familie.integrasjoner.client.rest.DokdistkanalRestClient
import no.nav.familie.integrasjoner.client.rest.FørstesidegeneratorClient
import no.nav.familie.integrasjoner.client.rest.OppgaveRestClient
import no.nav.familie.integrasjoner.client.rest.OrganisasjonRestClient
import no.nav.familie.integrasjoner.client.rest.PdlClientCredentialRestClient
import no.nav.familie.integrasjoner.client.rest.PdlRestClient
import no.nav.familie.integrasjoner.client.rest.RegoppslagRestClient
import no.nav.familie.integrasjoner.client.rest.SafRestClient
import no.nav.familie.integrasjoner.client.rest.SkyggesakRestClient
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import java.net.URI

class FssKlientTimeoutTest {
    @Test
    fun `alle FSS-klienter bruker timeout-wrapper på opprinnelig klient`() {
        val restClients = List(14) { mockk<RestClient>() }
        val hybridClients =
            mutableListOf(
                restClients[0],
                restClients[2],
                restClients[3],
                restClients[4],
                restClients[5],
                restClients[7],
                restClients[10],
                restClients[11],
                restClients[12],
                restClients[13],
            )
        val factory =
            mockk<EntraIDRestClientFactory> {
                every { lagHybridRestKlient(any(), any()) } answers { hybridClients.removeAt(0) }
                every { lagMaskinTilMaskinRestKlient(any()) } returns restClients[9]
            }
        val timeout =
            mockk<FssRestClientTimeout> {
                every { medTimeout(any()) } answers { firstArg() }
            }
        val url = URI.create("https://example.test")
        val scope = "test-scope"

        AaregRestClient(url, scope, factory, timeout)
        ArbeidOgInntektClient(url, restClients[1], timeout)
        DokarkivLogiskVedleggRestClient(url, scope, factory, timeout)
        DokdistkanalRestClient(url, scope, factory, timeout)
        DokdistRestClient(url, scope, factory, timeout)
        FørstesidegeneratorClient(url, scope, factory, timeout)
        ArbeidsfordelingRestClient(url, restClients[6], timeout)
        OppgaveRestClient(url, scope, factory, timeout)
        OrganisasjonRestClient(url, restClients[8], timeout)
        PdlClientCredentialRestClient(url, scope, factory, timeout)
        PdlRestClient(url, scope, factory, timeout)
        RegoppslagRestClient(url, scope, factory, timeout)
        SafRestClient(url, scope, factory, timeout)
        SkyggesakRestClient(url.toString(), scope, factory, timeout)

        restClients.forEach { client ->
            verify(exactly = 1) { timeout.medTimeout(client) }
        }
    }
}
