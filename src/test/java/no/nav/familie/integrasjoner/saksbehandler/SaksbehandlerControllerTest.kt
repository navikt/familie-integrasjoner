package no.nav.familie.integrasjoner.saksbehandler

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.containing
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.stubFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import no.nav.familie.integrasjoner.OppslagSpringRunnerTest
import no.nav.familie.kontrakter.felles.Ressurs
import no.nav.familie.kontrakter.felles.saksbehandler.Saksbehandler
import no.nav.familie.kontrakter.felles.saksbehandler.SaksbehandlerGrupper
import no.nav.familie.kontrakter.felles.saksbehandler.SaksbehandlerRequest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.resttestclient.exchange
import org.springframework.http.HttpEntity
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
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
    @BeforeEach
    fun setUp() {
        headers.setBearerAuth(lokalTestToken)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `skal kalle korrekt tjeneste for oppslag på id`(brukBody: Boolean) {
        val id = UUID.randomUUID()
        stubFor(
            get(urlEqualTo("/users/$id?\$select=givenName,surname,onPremisesSamAccountName,id,userPrincipalName,streetAddress,city"))
                .willReturn(
                    aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            """{
                               "givenName": "Bob",
                               "surname": "Burger",
                               "id": "$id",
                               "userPrincipalName": "Bob.Burger@nav.no",
                               "onPremisesSamAccountName": "B857496",
                               "streetAddress": "4415",
                               "city": "Skien"
                            }""",
                        ),
                ),
        )
        val uri = oppslagsUri(id.toString(), brukBody)

        val response: ResponseEntity<Ressurs<Saksbehandler>> =
            restTemplate.exchange(
                uri,
                if (brukBody) HttpMethod.POST else HttpMethod.GET,
                oppslagsEntity(id.toString(), brukBody),
            )
        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        val saksbehandler = response.body!!.data!!
        assertThat(saksbehandler.fornavn).isEqualTo("Bob")
        assertThat(saksbehandler.etternavn).isEqualTo("Burger")
        assertThat(saksbehandler.navIdent).isEqualTo("B857496")
        assertThat(saksbehandler.enhet).isEqualTo("4415")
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
    @ValueSource(booleans = [false, true])
    fun `skal støtte oppslag med e-post`(brukBody: Boolean) {
        val epost = "syntetisk@example.invalid"
        val azureId = UUID.randomUUID()
        stubFor(
            get(urlPathEqualTo("/users/$epost")).willReturn(
                aResponse()
                    .withHeader("Content-Type", "application/json")
                    .withBody(
                        """{"id":"$azureId","givenName":"Test","surname":"Test","onPremisesSamAccountName":"Z999999","userPrincipalName":"$epost","streetAddress":"4415","city":"Skien"}""",
                    ),
            ),
        )

        val response: ResponseEntity<Ressurs<Saksbehandler>> =
            restTemplate.exchange(
                oppslagsUri(epost, brukBody),
                if (brukBody) HttpMethod.POST else HttpMethod.GET,
                oppslagsEntity(epost, brukBody),
            )

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(response.body?.data?.navIdent).isEqualTo("Z999999")
        assertThat(response.body?.data?.enhet).isEqualTo("4415")
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "{}", "{\"id\":null}", "{\"id\":{}}"])
    fun `nye oppslag krever body med id`(body: String) {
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

    companion object {
        const val BASE_URL = "/api/saksbehandler"
    }
}
