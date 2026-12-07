package no.nav.familie.integrasjoner.config

import org.eclipse.jetty.client.HttpClient
import org.springframework.beans.factory.DisposableBean
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.time.Duration

@Component
class FssRestClientTimeout : DisposableBean {
    private val timeout = Duration.ofSeconds(60)
    private val httpClient: HttpClient = lagJettyHttpClient(timeout)

    fun medTimeout(restClient: RestClient): RestClient = restClient.medTimeout(httpClient, timeout)

    override fun destroy() {
        httpClient.stop()
    }
}
