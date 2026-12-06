package no.nav.familie.integrasjoner.config

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import no.nav.familie.felles.tokenklient.tokenx.TokenXClient
import no.nav.familie.log.NavHttpHeaders
import no.nav.familie.sikkerhet.EksternBrukerUtils
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import org.springframework.test.util.ReflectionTestUtils
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFunction
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.bodyToMono
import reactor.core.publisher.Mono
import reactor.netty.DisposableServer
import reactor.netty.http.client.HttpClient
import reactor.netty.http.server.HttpServer
import java.net.URI
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

class GraphQLWebClientConfigTest {
    @Nested
    inner class ExchangeBearerTokenFilterTest {
        private val tokenXClient: TokenXClient = mockk()
        private val exchangeTokenXBearerTokenFilter =
            GraphQLWebClientConfig.ExchangeTokenXBearerTokenFilter(
                tokenXClient = tokenXClient,
                scope = "api://test-scope/.default",
            )

        @BeforeEach
        fun setUp() {
            mockkObject(EksternBrukerUtils)
        }

        @AfterEach
        fun tearDown() {
            unmockkObject(EksternBrukerUtils)
        }

        @Test
        fun `skal veksle brukertoken via TokenXClient og sette nytt token i Authorization-header`() {
            // Arrange
            val request = ClientRequest.create(HttpMethod.GET, URI.create("https://test.no/api/test")).build()
            val response = ClientResponse.create(HttpStatus.OK).build()
            val filteredRequestSlot = slot<ClientRequest>()
            val mockedExchangeFunction: ExchangeFunction = mockk()

            every { EksternBrukerUtils.getBearerTokenForLoggedInUser() } returns "bruker-token"
            every { tokenXClient.hentToken("api://test-scope/.default", "bruker-token") } returns "vekslet-token"
            every { mockedExchangeFunction.exchange(capture(filteredRequestSlot)) } returns Mono.just(response)

            // Act
            exchangeTokenXBearerTokenFilter.filter(request, mockedExchangeFunction).block()

            // Assert
            val capturedRequest = filteredRequestSlot.captured
            assertThat(capturedRequest.headers().toSingleValueMap())
                .containsEntry("Authorization", "Bearer vekslet-token")
        }

        @Test
        fun `skal propagere exception dersom henting av brukertoken feiler`() {
            // Arrange
            val request = ClientRequest.create(HttpMethod.GET, URI.create("https://test.no/api/test")).build()
            val mockedExchangeFunction: ExchangeFunction = mockk()

            every { EksternBrukerUtils.getBearerTokenForLoggedInUser() } throws IllegalStateException("Ingen innlogget bruker")

            // Act & Assert
            assertThrows<IllegalStateException> {
                exchangeTokenXBearerTokenFilter.filter(request, mockedExchangeFunction).block()
            }
        }

        @Test
        fun `skal propagere exception dersom TokenXClient feiler`() {
            // Arrange
            val request = ClientRequest.create(HttpMethod.GET, URI.create("https://test.no/api/test")).build()
            val mockedExchangeFunction: ExchangeFunction = mockk()

            every { EksternBrukerUtils.getBearerTokenForLoggedInUser() } returns "bruker-token"
            every { tokenXClient.hentToken(any(), any()) } throws RuntimeException("Token exchange feilet")

            // Act & Assert
            assertThrows<RuntimeException> {
                exchangeTokenXBearerTokenFilter.filter(request, mockedExchangeFunction).block()
            }
        }
    }

    @Nested
    inner class ConsumerIdFilter {
        @Test
        fun `skal legge til servicebruker som NAV_CONSUMER_ID i request headers når service bruker er satt`() {
            // Arrange
            val serviceUser = "test-service-user"
            val appName = "test-app"
            val consumerIdFilter = GraphQLWebClientConfig.ConsumerIdFilter(serviceUser, appName)
            val mockedExchangeFunction: ExchangeFunction = mockk()
            val request = ClientRequest.create(HttpMethod.GET, URI.create("https://test.no/api")).build()
            val response = ClientResponse.create(HttpStatus.OK).build()
            val filteredRequestSlot = slot<ClientRequest>()

            every { mockedExchangeFunction.exchange(capture(filteredRequestSlot)) } returns Mono.just(response)

            // Act
            consumerIdFilter.filter(request, mockedExchangeFunction).block()

            // Assert
            val capturedFilteredRequest = filteredRequestSlot.captured
            assertThat(capturedFilteredRequest.headers().toSingleValueMap())
                .containsKey(NavHttpHeaders.NAV_CONSUMER_ID.asString())
                .containsEntry(NavHttpHeaders.NAV_CONSUMER_ID.asString(), serviceUser)
        }

        @Test
        fun `skal bruke appnavn som NAV_CONSUMER_ID i request headers når service bruker ikke er satt`() {
            // Arrange
            val serviceUser = ""
            val appName = "test-app"
            val consumerIdFilter = GraphQLWebClientConfig.ConsumerIdFilter(serviceUser, appName)
            val mockedExchangeFunction: ExchangeFunction = mockk()
            val request = ClientRequest.create(HttpMethod.GET, URI.create("https://test.no/api")).build()
            val response = ClientResponse.create(HttpStatus.OK).build()
            val filteredRequestSlot = slot<ClientRequest>()

            every { mockedExchangeFunction.exchange(capture(filteredRequestSlot)) } returns Mono.just(response)

            // Act
            consumerIdFilter.filter(request, mockedExchangeFunction).block()

            // Assert
            val capturedFilteredRequest = filteredRequestSlot.captured
            assertThat(capturedFilteredRequest.headers().toSingleValueMap())
                .containsKey(NavHttpHeaders.NAV_CONSUMER_ID.asString())
                .containsEntry(NavHttpHeaders.NAV_CONSUMER_ID.asString(), appName)
        }
    }

    @Nested
    inner class SafSelvbetjeningHttpClient {
        private var server: DisposableServer? = null

        @AfterEach
        fun tearDown() {
            server?.disposeNow()
        }

        @Test
        fun `skal åpne ny forbindelse når den forrige har stått ubrukt lenger enn maks tomgangstid`() {
            // Arrange
            val antallForbindelser = AtomicInteger()
            val port =
                HttpServer
                    .create()
                    .port(0)
                    .doOnChannelInit { _, _, _ -> antallForbindelser.incrementAndGet() }
                    .handle { _, response -> response.sendString(Mono.just("ok")) }
                    .bindNow()
                    .also { server = it }
                    .port()
            val webClient =
                WebClient
                    .builder()
                    .clientConnector(ReactorClientHttpConnector(lagSafSelvbetjeningHttpClient(maksTomgangstid = Duration.ofMillis(100))))
                    .baseUrl("http://localhost:$port")
                    .build()

            // Act
            webClient
                .get()
                .retrieve()
                .bodyToMono<String>()
                .block()
            Thread.sleep(300)
            webClient
                .get()
                .retrieve()
                .bodyToMono<String>()
                .block()

            // Assert
            assertThat(antallForbindelser.get()).isEqualTo(2)
        }

        @Test
        fun `skal bruke gzip og 15 sekunders svartimeout i klienten mot SAF`() {
            // Arrange + Act
            val builder = GraphQLWebClientConfig().tokenXWebClientBuilder(mockk(), mockk(), mockk())

            // Assert
            val connector = ReflectionTestUtils.getField(builder, "connector") as ReactorClientHttpConnector
            val httpClient = ReflectionTestUtils.getField(connector, "httpClient") as HttpClient
            assertThat(httpClient.configuration().isAcceptGzip).isTrue()
            assertThat(httpClient.configuration().responseTimeout()).isEqualTo(Duration.ofSeconds(15))
        }
    }
}
