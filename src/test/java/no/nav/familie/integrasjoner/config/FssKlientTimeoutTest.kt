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
import no.nav.familie.integrasjoner.client.rest.RegoppslagRestClient
import no.nav.familie.integrasjoner.client.rest.SafRestClient
import no.nav.familie.integrasjoner.client.rest.SkyggesakRestClient
import org.assertj.core.api.Assertions.assertThat
import org.eclipse.jetty.client.HttpClient
import org.junit.jupiter.api.Test
import org.springframework.http.client.ClientHttpRequestInterceptor
import org.springframework.http.client.JettyClientHttpRequestFactory
import org.springframework.test.util.ReflectionTestUtils
import org.springframework.web.client.RestClient
import java.net.URI
import java.time.Duration

class FssKlientTimeoutTest {
    @Test
    fun `øvrige FSS-klienter bruker timeout-wrapper på opprinnelig klient`() {
        val restClients = List(12) { mockk<RestClient>() }
        val hybridClients =
            mutableListOf(
                restClients[0],
                restClients[2],
                restClients[3],
                restClients[4],
                restClients[5],
                restClients[7],
                restClients[9],
                restClients[10],
                restClients[11],
            )
        val factory =
            mockk<EntraIDRestClientFactory> {
                every { lagHybridRestKlient(any(), any()) } answers { hybridClients.removeAt(0) }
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
        RegoppslagRestClient(url, scope, factory, timeout)
        SafRestClient(url, scope, factory, timeout)
        SkyggesakRestClient(url.toString(), scope, factory, timeout)

        restClients.forEach { client ->
            verify(exactly = 1) { timeout.medTimeout(client) }
        }
    }

    @Test
    fun `PDL-klientene bruker separate Jetty-klienter med 60 sekunders timeout og stopper dem`() {
        val interceptor = ClientHttpRequestInterceptor { request, body, execution -> execution.execute(request, body) }
        val originalRestClient = RestClient.builder().requestInterceptor(interceptor).build()
        val factory =
            mockk<EntraIDRestClientFactory> {
                every { lagHybridRestKlient(any(), any()) } returns originalRestClient
                every { lagMaskinTilMaskinRestKlient(any()) } returns originalRestClient
            }
        val url = URI.create("https://example.test")
        val scope = "test-scope"
        val pdlRestClient =
            no.nav.familie.integrasjoner.client.rest
                .PdlRestClient(url, scope, factory)
        val pdlClientCredentialRestClient =
            no.nav.familie.integrasjoner.client.rest
                .PdlClientCredentialRestClient(url, scope, factory)
        val pdlConfiguredRestClient = ReflectionTestUtils.getField(pdlRestClient, "restClient") as RestClient
        val credentialConfiguredRestClient = ReflectionTestUtils.getField(pdlClientCredentialRestClient, "restClient") as RestClient
        val pdlRequestFactory = requestFactory(pdlConfiguredRestClient)
        val credentialRequestFactory = requestFactory(credentialConfiguredRestClient)
        val pdlHttpClient = httpClient(pdlRequestFactory)
        val credentialHttpClient = httpClient(credentialRequestFactory)

        try {
            pdlHttpClient.start()
            credentialHttpClient.start()

            assertThat(pdlHttpClient).isNotSameAs(credentialHttpClient)
            listOf(pdlRequestFactory, credentialRequestFactory).forEach { requestFactory ->
                assertThat(ReflectionTestUtils.getField(requestFactory, "readTimeout")).isEqualTo(Duration.ofSeconds(60).toMillis())
                assertThat(httpClient(requestFactory).idleTimeout).isEqualTo(Duration.ofSeconds(60).toMillis())
            }
            listOf(pdlConfiguredRestClient, credentialConfiguredRestClient).forEach { client ->
                val interceptors = ReflectionTestUtils.getField(client, "interceptors") as List<*>
                assertThat(interceptors).contains(interceptor)
            }
        } finally {
            try {
                pdlRestClient.destroy()
            } finally {
                pdlClientCredentialRestClient.destroy()
            }
        }

        assertThat(pdlHttpClient.isStopped).isTrue()
        assertThat(credentialHttpClient.isStopped).isTrue()
    }

    private fun requestFactory(client: RestClient): JettyClientHttpRequestFactory = ReflectionTestUtils.getField(client, "clientRequestFactory") as JettyClientHttpRequestFactory

    private fun httpClient(requestFactory: JettyClientHttpRequestFactory): HttpClient = ReflectionTestUtils.getField(requestFactory, "httpClient") as HttpClient
}
