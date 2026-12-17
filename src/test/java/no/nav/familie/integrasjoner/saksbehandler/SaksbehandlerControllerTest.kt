package no.nav.familie.integrasjoner.saksbehandler

import ch.qos.logback.classic.Logger
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.containing
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.stubFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.github.tomakehurst.wiremock.client.WireMock.verify
import no.nav.familie.integrasjoner.OppslagSpringRunnerTest
import no.nav.familie.integrasjoner.config.ApiExceptionHandler
import no.nav.familie.integrasjoner.config.featureToggle.FeatureToggle.SAKSBEHANDLER_VIA_ENTRA_PROXY
import no.nav.familie.integrasjoner.config.featureToggle.FeatureToggleService
import no.nav.familie.kontrakter.felles.Ressurs
import no.nav.familie.kontrakter.felles.saksbehandler.Saksbehandler
import no.nav.familie.kontrakter.felles.saksbehandler.SaksbehandlerGrupper
import no.nav.familie.kontrakter.felles.saksbehandler.SaksbehandlerRequest
import no.nav.familie.log.filter.RequestTimeFilter
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.Mockito.`when`
import org.slf4j.LoggerFactory
import org.springframework.boot.resttestclient.exchange
import org.springframework.http.HttpEntity
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.web.util.UriComponentsBuilder
import org.wiremock.spring.ConfigureWireMock
import org.wiremock.spring.EnableWireMock
import java.util.UUID

@ActiveProfiles("integrasjonstest", "mock-oauth")
@TestPropertySource(properties = ["AAD_GRAPH_API_URI=http://localhost:28085"])
@EnableWireMock(
    ConfigureWireMock(name = "saksbehandler", port = 28085),
)
class SaksbehandlerControllerTest : OppslagSpringRunnerTest() {
    @MockitoBean
    private lateinit var featureToggleService: FeatureToggleService

    private val oppslagsloggere = listOf(RequestTimeFilter::class.java, ApiExceptionHandler::class.java).map { LoggerFactory.getLogger(it) as Logger }

    @BeforeEach
    fun setUp() {
        headers.setBearerAuth(lokalTestToken)
        oppslagsloggere.forEach { it.addAppender(listAppender) }
    }

    @AfterEach
    fun fjernLoggoppsamler() {
        oppslagsloggere.forEach { it.detachAppender(listAppender) }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `skal kalle korrekt tjeneste for oppslag på navIdent`(brukBody: Boolean) {
        val navIdent = "B857496"
        val id = UUID.randomUUID()
        stubFor(
            get(urlPathEqualTo("/users"))
                .withQueryParam(
                    "\$search",
                    equalTo("\"onPremisesSamAccountName:B857496\""),
                ).withQueryParam(
                    "\$select",
                    containing("givenName,surname,onPremisesSamAccountName,id,userPrincipalName,streetAddress,city"),
                ).willReturn(
                    aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            """{
                               "value": [
                                   {
                                     "givenName": "Bob",
                                     "surname": "Burger",
                                     "id": "$id",
                                     "userPrincipalName": "Bob.Burger@nav.no",
                                     "onPremisesSamAccountName": "$navIdent",
                                     "streetAddress": "4415",
                                     "city": "Skien"
                                   }
                               ]
                            }""",
                        ),
                ),
        )
        val uri = oppslagsUri(navIdent, brukBody)

        val response: ResponseEntity<Ressurs<Saksbehandler>> =
            restTemplate.exchange(
                uri,
                if (brukBody) HttpMethod.POST else HttpMethod.GET,
                oppslagsEntity(navIdent, brukBody),
            )
        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        val saksbehandler = response.body!!.data!!
        assertThat(saksbehandler.fornavn).isEqualTo("Bob")
        assertThat(saksbehandler.etternavn).isEqualTo("Burger")
        assertThat(saksbehandler.navIdent).isEqualTo(navIdent)
        assertThat(saksbehandler.enhet).isEqualTo("4415")
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `skal kalle korrekt tjeneste for henting av grupper på navident`(brukBody: Boolean) {
        val navIdent = "B857496"
        val azureId = UUID.randomUUID()
        stubFor(
            get(urlPathEqualTo("/users"))
                .withQueryParam(
                    "\$search",
                    equalTo("\"onPremisesSamAccountName:B857496\""),
                ).withQueryParam(
                    "\$select",
                    containing("givenName,surname,onPremisesSamAccountName,id,userPrincipalName,streetAddress,city"),
                ).willReturn(
                    aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            """{
                               "value": [
                                   {
                                     "givenName": "Bob",
                                     "surname": "Burger",
                                     "id": "$azureId",
                                     "userPrincipalName": "Bob.Burger@nav.no",
                                     "onPremisesSamAccountName": "$navIdent",
                                     "streetAddress": "4415",
                                     "city": "Skien"
                                   }
                               ]
                            }""",
                        ),
                ),
        )
        stubFor(
            get(urlEqualTo("/users/$azureId/memberOf?\$top=250"))
                .willReturn(
                    aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            """{
                              "value": [
                                {
                                  "id": "4c1de7e3-2aa2-41a9-8896-cc39c8f5d1c0",
                                  "displayName": "ENHET_2103"
                                }
                              ]
                            }""",
                        ),
                ),
        )
        val uri = oppslagsUri(navIdent, brukBody, grupper = true)

        val response: ResponseEntity<Ressurs<SaksbehandlerGrupper>> =
            restTemplate.exchange(
                uri,
                if (brukBody) HttpMethod.POST else HttpMethod.GET,
                oppslagsEntity(navIdent, brukBody),
            )

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        val azureAdMemberOfResponse = response.body!!.data!!

        assertThat(azureAdMemberOfResponse.value.size).isEqualTo(1)
        assertThat(azureAdMemberOfResponse.value[0].displayName).isEqualTo("ENHET_2103")
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "{}", "{\"navIdent\":null}", "{\"navIdent\":{}}"])
    fun `nye oppslag krever body med navIdent`(body: String) {
        headers.contentType = MediaType.APPLICATION_JSON
        listOf("", "/grupper").forEach { path ->
            val response: ResponseEntity<Ressurs<Any>> =
                restTemplate.exchange(
                    localhost("$BASE_URL$path"),
                    HttpMethod.POST,
                    HttpEntity(body, headers),
                )

            assertThat(response.statusCode).isEqualTo(HttpStatus.BAD_REQUEST)
            assertThat(response.body?.status).isEqualTo(Ressurs.Status.FEILET)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "/grupper"])
    fun `nye oppslag krever token`(path: String) {
        headers.clear()
        headers.contentType = MediaType.APPLICATION_JSON
        val response: ResponseEntity<String> =
            restTemplate.exchange(
                localhost("$BASE_URL$path"),
                HttpMethod.POST,
                HttpEntity<String>(headers),
            )

        assertThat(response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    fun `skal hente saksbehandler fra Entra-proxy med enhetsnavn fra NORG`() {
        brukEntraProxy()
        stubEntraProxy(
            "/api/v1/ansatt/Z999999",
            """{"navIdent":"Z999999","fornavn":"Test","etternavn":"Saksbehandler","enhet":{"enhetnummer":"4415","navn":"Nav Skien"}}""",
        )

        val response: ResponseEntity<Ressurs<Saksbehandler>> =
            restTemplate.exchange(localhost("$BASE_URL/Z999999"), HttpMethod.GET, HttpEntity<String>(headers))

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(response.body?.data)
            .usingRecursiveComparison()
            .isEqualTo(Saksbehandler("Z999999", "Test", "Saksbehandler", "4415", "Nav Skien"))
        verifiserIngenGraphKall()
    }

    @ParameterizedTest
    @ValueSource(strings = ["null", ""])
    fun `skal returnere ikke funnet når Entra-proxy ikke har en saksbehandler`(svar: String) {
        brukEntraProxy()
        stubEntraProxy("/api/v1/ansatt/Z999999", svar)

        val response = hentRåttSvar("Z999999")

        assertThat(response.statusCode).isEqualTo(HttpStatus.NOT_FOUND)
        assertThat(response.body).contains("Saksbehandler ikke funnet").doesNotContain("Z999999")
        verifiserIngenGraphKall()
    }

    @Test
    fun `skal mappe gruppe-ID og rollenavn fra Entra-proxy til dagens kontrakt`() {
        brukEntraProxy()
        val gruppeId = UUID.randomUUID()
        stubEntraProxy("/api/v1/ansatt/tilganger/Z999999", """[{"gruppeId":"$gruppeId","rolle":"ENHET_4415"}]""")

        val response: ResponseEntity<Ressurs<SaksbehandlerGrupper>> =
            restTemplate.exchange(localhost("$BASE_URL/Z999999/grupper"), HttpMethod.GET, HttpEntity<String>(headers))

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        val gruppe =
            response.body!!
                .data!!
                .value
                .single()
        assertThat(gruppe.id).isEqualTo(gruppeId.toString())
        assertThat(gruppe.displayName).isEqualTo("ENHET_4415")
        verifiserIngenGraphKall()
    }

    @Test
    fun `skal beholde en gyldig tom gruppeliste`() {
        brukEntraProxy()
        stubEntraProxy("/api/v1/ansatt/tilganger/Z999999", "[]")

        val response: ResponseEntity<Ressurs<SaksbehandlerGrupper>> =
            restTemplate.exchange(localhost("$BASE_URL/Z999999/grupper"), HttpMethod.GET, HttpEntity<String>(headers))

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(response.body?.data?.value).isEmpty()
        verifiserIngenGraphKall()
    }

    @ParameterizedTest
    @ValueSource(strings = ["test@example.org", "00000000-0000-0000-0000-000000000001/grupper", "ABC1234/grupper"])
    fun `skal avvise ugyldig Nav-ident uten oppslag`(sti: String) {
        brukEntraProxy()

        val response = hentRåttSvar(sti)

        assertThat(response.statusCode).isEqualTo(HttpStatus.BAD_REQUEST)
        assertThat(response.body).contains("Oppslaget krever en gyldig Nav-ident")
        verify(0, getRequestedFor(urlPathMatching("/api/v1/ansatt/.*")))
        verifiserIngenGraphKall()
    }

    @ParameterizedTest
    @CsvSource("404, 404", "503, 503", "401, 502", "403, 502")
    fun `skal returnere kontrollert feil uten rått svarinnhold eller Graph-reserve`(
        statusFraProxy: Int,
        forventetStatus: Int,
    ) {
        brukEntraProxy()
        val råttSvar = "Privat svarinnhold fra teststubben"
        stubEntraProxy("/api/v1/ansatt/Z999999", """{"detail":"$råttSvar"}""", statusFraProxy)

        val response = hentRåttSvar("Z999999")

        assertThat(response.statusCode.value()).isEqualTo(forventetStatus)
        assertThat(response.headers.getFirst("WWW-Authenticate")).isNull()
        assertThat(response.body).contains("HTTP $statusFraProxy").doesNotContain(råttSvar, "Z999999")
        assertThat(loggingEvents.map { it.formattedMessage })
            .anySatisfy { assertThat(it).contains("/api/saksbehandler/{id}") }
            .allSatisfy { assertThat(it).doesNotContain(råttSvar, "Z999999") }
        verifiserIngenGraphKall()
    }

    @Test
    fun `skal videreføre ikke funnet fra Entra-proxy ved henting av grupper`() {
        brukEntraProxy()
        val råttSvar = "Privat svarinnhold fra teststubben"
        stubEntraProxy("/api/v1/ansatt/tilganger/Z999999", råttSvar, HttpStatus.NOT_FOUND.value())

        val response = hentRåttSvar("Z999999/grupper")

        assertThat(response.statusCode).isEqualTo(HttpStatus.NOT_FOUND)
        assertThat(response.body).doesNotContain(råttSvar, "Z999999")
        verify(1, getRequestedFor(urlEqualTo("/api/v1/ansatt/tilganger/Z999999")))
        verifiserIngenGraphKall()
    }

    @Test
    fun `skal avvise en gruppeliste med manglende gruppe-ID`() {
        brukEntraProxy()
        stubEntraProxy("/api/v1/ansatt/tilganger/Z999999", """[{"gruppeId":null,"rolle":"ENHET_4415"}]""")

        val response = hentRåttSvar("Z999999/grupper")

        assertThat(response.statusCode).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR)
        assertThat(response.body).doesNotContain("ENHET_4415", "Z999999")
        verifiserIngenGraphKall()
    }

    @Test
    fun `skal avvise en saksbehandler med manglende fornavn`() {
        brukEntraProxy()
        stubEntraProxy(
            "/api/v1/ansatt/Z999999",
            """{"navIdent":"Z999999","fornavn":null,"etternavn":"Saksbehandler","enhet":{"enhetnummer":"4415","navn":"Nav Skien"}}""",
        )

        val response = hentRåttSvar("Z999999")

        assertThat(response.statusCode).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR)
        assertThat(response.body).doesNotContain("Z999999")
        verifiserIngenGraphKall()
    }

    @Test
    fun `skal beholde vedtaksløsningen som spesialtilfelle når Entra-proxy er valgt`() {
        brukEntraProxy()

        val response: ResponseEntity<Ressurs<Saksbehandler>> =
            restTemplate.exchange(localhost("$BASE_URL/VL"), HttpMethod.GET, HttpEntity<String>(headers))

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(response.body?.data?.navIdent).isEqualTo("VL")
        verify(0, getRequestedFor(urlPathMatching("/api/v1/ansatt/.*")))
        verifiserIngenGraphKall()
    }

    private fun oppslagsUri(
        id: String,
        brukBody: Boolean,
        grupper: Boolean = false,
    ): String =
        if (brukBody) {
            localhost(if (grupper) "$BASE_URL/grupper" else BASE_URL)
        } else {
            UriComponentsBuilder
                .fromUriString(localhost(BASE_URL))
                .pathSegment(id)
                .apply { if (grupper) pathSegment("grupper") }
                .toUriString()
        }

    private fun oppslagsEntity(
        id: String,
        brukBody: Boolean,
    ) = HttpEntity(if (brukBody) SaksbehandlerRequest(id) else null, headers)

    private fun brukEntraProxy() {
        `when`(featureToggleService.isEnabled(SAKSBEHANDLER_VIA_ENTRA_PROXY)).thenReturn(true)
    }

    private fun stubEntraProxy(
        sti: String,
        body: String,
        status: Int = 200,
    ) {
        stubFor(get(urlEqualTo(sti)).willReturn(aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody(body)))
    }

    private fun hentRåttSvar(sti: String): ResponseEntity<String> = restTemplate.exchange(localhost("$BASE_URL/$sti"), HttpMethod.GET, HttpEntity<String>(headers))

    private fun verifiserIngenGraphKall() {
        verify(0, getRequestedFor(urlPathMatching("/users.*")))
    }

    companion object {
        const val BASE_URL = "/api/saksbehandler"
    }
}
