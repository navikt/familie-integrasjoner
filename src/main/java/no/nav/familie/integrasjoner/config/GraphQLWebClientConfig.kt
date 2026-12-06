package no.nav.familie.integrasjoner.config

import com.expediagroup.graphql.client.spring.GraphQLWebClient
import no.nav.familie.felles.tokenklient.tokenx.TokenXClient
import no.nav.familie.log.IdUtils
import no.nav.familie.log.NavHttpHeaders
import no.nav.familie.log.mdc.MDCConstants
import no.nav.familie.sikkerhet.EksternBrukerUtils
import org.slf4j.MDC
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFilterFunction
import org.springframework.web.reactive.function.client.ExchangeFunction
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import reactor.netty.http.client.HttpClient
import reactor.netty.resources.ConnectionProvider
import java.time.Duration

@Configuration
class GraphQLWebClientConfig {
    @Bean("SafSelvbetjening")
    fun graphqlSafSelvbetjeningClient(
        @Value("\${SAF_SELVBETJENING_URL}") safSelvbetjeningURI: String,
        @Qualifier("TokenXWebClient") tokenXWebClientBuilder: WebClient.Builder,
    ): GraphQLWebClient =
        GraphQLWebClient(
            url = "$safSelvbetjeningURI/graphql",
            builder = tokenXWebClientBuilder,
        )

    @Bean("TokenXWebClient")
    fun tokenXWebClientBuilder(
        exchangeTokenXBearerTokenFilter: ExchangeTokenXBearerTokenFilter,
        consumerIdFilter: ConsumerIdFilter,
        callIdFilter: CallIdFilter,
    ): WebClient.Builder =
        WebClient
            .builder()
            .clientConnector(ReactorClientHttpConnector(lagSafSelvbetjeningHttpClient()))
            .filter(exchangeTokenXBearerTokenFilter)
            .filter(consumerIdFilter)
            .filter(callIdFilter)

    @Component
    class ExchangeTokenXBearerTokenFilter(
        private val tokenXClient: TokenXClient,
        @Value("\${SAF_TOKENX_SCOPE}") private val scope: String,
    ) : ExchangeFilterFunction {
        override fun filter(
            request: ClientRequest,
            next: ExchangeFunction,
        ): Mono<ClientResponse> {
            val brukerToken = EksternBrukerUtils.getBearerTokenForLoggedInUser()
            val accessToken = tokenXClient.hentToken(scope = scope, brukerToken = brukerToken)
            val filtered =
                ClientRequest
                    .from(request)
                    .headers {
                        it.setBearerAuth(accessToken)
                    }.build()

            return next.exchange(filtered)
        }
    }

    @Component
    class ConsumerIdFilter(
        @Value("\${credential.username:}") private val serviceUser: String,
        @Value("\${application.name}") private val appName: String,
    ) : ExchangeFilterFunction {
        override fun filter(
            request: ClientRequest,
            next: ExchangeFunction,
        ): Mono<ClientResponse> {
            val filtered =
                ClientRequest
                    .from(request)
                    .headers {
                        it.set(NavHttpHeaders.NAV_CONSUMER_ID.asString(), serviceUser.ifBlank { appName })
                    }.build()

            return next.exchange(filtered)
        }
    }

    @Component
    class CallIdFilter : ExchangeFilterFunction {
        override fun filter(
            request: ClientRequest,
            next: ExchangeFunction,
        ): Mono<ClientResponse> {
            val filtered =
                ClientRequest
                    .from(request)
                    .headers {
                        it.set(
                            NavHttpHeaders.NAV_CALL_ID.asString(),
                            MDC.get(MDCConstants.MDC_CALL_ID) ?: IdUtils.generateId(),
                        )
                    }.build()

            return next.exchange(filtered)
        }
    }
}

// SAF-forbindelser som står ubrukt i over 5 minutter blir brutt uten at vi får vite det, så de må kastes før det.
fun lagSafSelvbetjeningHttpClient(maksTomgangstid: Duration = Duration.ofSeconds(60)): HttpClient =
    HttpClient
        .create(
            ConnectionProvider
                .builder("saf-selvbetjening")
                .maxIdleTime(maksTomgangstid)
                .build(),
        ).compress(true)
        .responseTimeout(Duration.ofSeconds(15))
