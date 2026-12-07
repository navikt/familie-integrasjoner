package no.nav.familie.integrasjoner.config

import org.assertj.core.api.Assertions.assertThat
import org.eclipse.jetty.client.HttpClient
import org.junit.jupiter.api.Test
import org.springframework.http.client.ClientHttpRequestInterceptor
import org.springframework.http.client.JettyClientHttpRequestFactory
import org.springframework.test.util.ReflectionTestUtils
import org.springframework.web.client.RestClient
import java.time.Duration

class FssRestClientTimeoutTest {
    @Test
    fun `sets 60 second timeouts on request factory and Jetty client`() {
        val client = FssRestClientTimeout().medTimeout(RestClient.builder().build())
        val requestFactory = requestFactory(client)
        val httpClient = httpClient(requestFactory)

        assertThat(ReflectionTestUtils.getField(requestFactory, "readTimeout")).isEqualTo(Duration.ofSeconds(60).toMillis())
        assertThat(httpClient.idleTimeout).isEqualTo(Duration.ofSeconds(60).toMillis())
    }

    @Test
    fun `preserves existing interceptors`() {
        val interceptor = ClientHttpRequestInterceptor { request, body, execution -> execution.execute(request, body) }
        val originalClient = RestClient.builder().requestInterceptor(interceptor).build()

        val timedClient = FssRestClientTimeout().medTimeout(originalClient)
        val interceptors = ReflectionTestUtils.getField(timedClient, "interceptors") as List<*>

        assertThat(interceptors).contains(interceptor)
    }

    @Test
    fun `stops Jetty client on destroy`() {
        val timeout = FssRestClientTimeout()
        val client = timeout.medTimeout(RestClient.builder().build())
        val httpClient = httpClient(requestFactory(client))
        httpClient.start()

        timeout.destroy()

        assertThat(httpClient.isStopped).isTrue()
    }

    private fun requestFactory(client: RestClient): JettyClientHttpRequestFactory = ReflectionTestUtils.getField(client, "clientRequestFactory") as JettyClientHttpRequestFactory

    private fun httpClient(requestFactory: JettyClientHttpRequestFactory): HttpClient = ReflectionTestUtils.getField(requestFactory, "httpClient") as HttpClient
}
