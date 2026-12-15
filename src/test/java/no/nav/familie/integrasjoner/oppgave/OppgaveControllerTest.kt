package no.nav.familie.integrasjoner.oppgave

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import com.github.tomakehurst.wiremock.client.WireMock
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.exactly
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath
import com.github.tomakehurst.wiremock.client.WireMock.okJson
import com.github.tomakehurst.wiremock.client.WireMock.patch
import com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.status
import com.github.tomakehurst.wiremock.client.WireMock.stubFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.verify
import no.nav.familie.integrasjoner.MockOAuth2ServerInitializer
import no.nav.familie.integrasjoner.OppslagSpringRunnerTest
import no.nav.familie.integrasjoner.config.ApiExceptionHandler
import no.nav.familie.kontrakter.felles.Ressurs
import no.nav.familie.kontrakter.felles.Tema
import no.nav.familie.kontrakter.felles.jsonMapper
import no.nav.familie.kontrakter.felles.oppgave.FinnMappeResponseDto
import no.nav.familie.kontrakter.felles.oppgave.FordelOppgaveRequest
import no.nav.familie.kontrakter.felles.oppgave.IdentGruppe
import no.nav.familie.kontrakter.felles.oppgave.MappeDto
import no.nav.familie.kontrakter.felles.oppgave.OppdaterOppgaveNokkelordRequest
import no.nav.familie.kontrakter.felles.oppgave.Oppgave
import no.nav.familie.kontrakter.felles.oppgave.OppgaveIdentV2
import no.nav.familie.kontrakter.felles.oppgave.OppgaveResponse
import no.nav.familie.kontrakter.felles.oppgave.Oppgavetype
import no.nav.familie.kontrakter.felles.oppgave.OpprettOppgaveRequest
import no.nav.familie.kontrakter.felles.oppgave.StatusEnum
import no.nav.security.mock.oauth2.token.DefaultOAuth2TokenCallback
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import org.slf4j.LoggerFactory
import org.springframework.boot.resttestclient.exchange
import org.springframework.core.io.ClassPathResource
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
import org.wiremock.spring.ConfigureWireMock
import org.wiremock.spring.EnableWireMock
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.LocalDate
import java.util.UUID

@ActiveProfiles("integrasjonstest", "mock-oauth")
@TestPropertySource(properties = ["OPPGAVE_URL=http://localhost:28085", "AAD_GRAPH_API_URI=http://localhost:28085"])
@EnableWireMock(
    ConfigureWireMock(name = "OppgaveControllerTest", port = 28085),
)
class OppgaveControllerTest : OppslagSpringRunnerTest() {
    @BeforeEach
    fun setup() {
        val oppgaveControllerLogger =
            LoggerFactory.getLogger(OppgaveController::class.java) as Logger
        val oppgaveServiceLogger =
            LoggerFactory.getLogger(OppgaveService::class.java) as Logger
        val exceptionHandler =
            LoggerFactory.getLogger(ApiExceptionHandler::class.java) as Logger
        oppgaveControllerLogger.addAppender(listAppender)
        oppgaveServiceLogger.addAppender(listAppender)
        exceptionHandler.addAppender(listAppender)
        headers.setBearerAuth(lokalTestToken)
    }

    @Test
    fun `finnMapper med gyldig query returnerer mapper uten tema som skal filtreres bort`() {
        stubFor(
            get(GET_MAPPER_URL)
                .willReturn(
                    okJson(
                        jsonMapper.writeValueAsString(
                            FinnMappeResponseDto(
                                3,
                                listOf(
                                    MappeDto(
                                        1,
                                        "112",
                                        "4489",
                                    ),
                                    MappeDto(
                                        2,
                                        "132",
                                        "4489",
                                    ),
                                    MappeDto(
                                        id = 3,
                                        navn = "123",
                                        enhetsnr = "4489",
                                        tema = "PEN",
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
        )

        val response: ResponseEntity<Ressurs<FinnMappeResponseDto>> =
            restTemplate.exchange(
                localhost("/api/oppgave/mappe/sok?enhetsnr=1234567891011&opprettetFom=dcssdf&limit=50"),
                HttpMethod.GET,
                HttpEntity(null, headers),
            )

        assertThat(response.body?.data?.antallTreffTotalt).isEqualTo(2)
        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
    }

    @Test
    fun `skal logge stack trace og returnere internal server error ved IllegalStateException`() {
        val oppgave =
            Oppgave(
                aktoerId = "1234567891011",
                journalpostId = "1",
                beskrivelse = "test NPE",
                tema = Tema.KON,
            )

        val response: ResponseEntity<Ressurs<Map<String, Long>>> =
            restTemplate.exchange(
                localhost("/api/oppgave/$OPPGAVE_ID/oppdater"),
                HttpMethod.PATCH,
                HttpEntity(oppgave, headers),
            )

        assertThat(loggingEvents)
            .extracting<String, RuntimeException> { obj: ILoggingEvent -> obj.formattedMessage }
            .anyMatch { s: String -> s.contains("[Feil ved oppdatering av oppgave for null.][java.lang.IllegalStateException]") }
        assertThat(response.statusCode).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR)
    }

    @Test
    fun `skal logge og returnere internal server error ved restClientException`() {
        stubFor(get(GET_OPPGAVER_URL).willReturn(status(404)))

        val oppgave =
            Oppgave(
                id = OPPGAVE_ID,
                aktoerId = "1234567891011",
                journalpostId = "1",
                beskrivelse = "test RestClientException",
                tema = Tema.KON,
            )

        val response: ResponseEntity<Ressurs<Map<String, Long>>> =
            restTemplate.exchange(
                localhost("/api/oppgave/$OPPGAVE_ID/oppdater"),
                HttpMethod.PATCH,
                HttpEntity(oppgave, headers),
            )

        assertThat(loggingEvents)
            .extracting<String, RuntimeException> { obj: ILoggingEvent -> obj.formattedMessage }
            .anyMatch { it.contains("HttpClientErrorException") }
        assertThat(response.statusCode).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR)
    }

    @Test
    fun `skal opprette oppgave med mappeId, returnere oppgaveid og 201 Created`() {
        stubFor(post("/api/v1/oppgaver").willReturn(okJson(jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID)))))

        val beskrivelse = "--- 01.11.2026 10:00 (familie-ef-sak) --- \nGodkjenn vedtak"
        val opprettOppgave =
            OpprettOppgaveRequest(
                ident = OppgaveIdentV2(ident = "123456789012", gruppe = IdentGruppe.AKTOERID),
                fristFerdigstillelse = LocalDate.now().plusDays(3),
                behandlingstema = "behandlingstema",
                enhetsnummer = "enhetsnummer",
                tema = Tema.ENF,
                oppgavetype = Oppgavetype.BehandleSak,
                mappeId = 1234L,
                saksId = "saksid",
                beskrivelse = beskrivelse,
            )
        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost(OPPRETT_OPPGAVE_URL_V2),
                HttpMethod.POST,
                HttpEntity(opprettOppgave, headers),
            )

        assertThat(response.body?.data?.oppgaveId).isEqualTo(OPPGAVE_ID)
        assertThat(response.statusCode).isEqualTo(HttpStatus.CREATED)
        verify(
            exactly(1),
            postRequestedFor(urlEqualTo("/api/v1/oppgaver"))
                .withRequestBody(matchingJsonPath("$.mappeId", equalTo("1234")))
                .withRequestBody(matchingJsonPath("$.tildeltEnhetsnr", equalTo("enhetsnummer")))
                .withRequestBody(matchingJsonPath("$.beskrivelse", equalTo(beskrivelse))),
        )
        verify(exactly(1), anyRequestedFor(anyUrl()))
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["4489"])
    fun `skal opprette oppgave uten ident med eller uten enhet, returnere oppgaveid og 201 Created`(enhetsnummer: String?) {
        stubFor(post("/api/v1/oppgaver").willReturn(okJson(jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID)))))

        val opprettOppgave =
            OpprettOppgaveRequest(
                ident = null,
                fristFerdigstillelse = LocalDate.now().plusDays(3),
                behandlingstema = "behandlingstema",
                enhetsnummer = enhetsnummer,
                tema = Tema.BAR,
                oppgavetype = Oppgavetype.BehandleSak,
                saksId = "saksid",
                beskrivelse = "Oppgavetekst",
            )
        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost(OPPRETT_OPPGAVE_URL_V2),
                HttpMethod.POST,
                HttpEntity(opprettOppgave, headers),
            )

        assertThat(response.body?.data?.oppgaveId).isEqualTo(OPPGAVE_ID)
        assertThat(response.statusCode).isEqualTo(HttpStatus.CREATED)
    }

    @ParameterizedTest
    @EnumSource(value = IdentGruppe::class, names = ["AKTOERID", "FOLKEREGISTERIDENT"])
    fun `feil ved opprettelse gir trygg WARN-melding og beholder feilårsaken i svaret`(identGruppe: IdentGruppe) {
        val ident = "syntetisk-ident"
        val feilrespons = "syntetisk-feilrespons med $ident"
        stubFor(
            post("/api/v1/oppgaver")
                .willReturn(
                    aResponse()
                        .withStatus(400)
                        .withHeader("Content-Type", "application/json")
                        .withBody(feilrespons),
                ),
        )
        val opprettOppgave =
            OpprettOppgaveRequest(
                ident = OppgaveIdentV2(ident = ident, gruppe = identGruppe),
                fristFerdigstillelse = LocalDate.now().plusDays(3),
                behandlingstema = "behandlingstema",
                enhetsnummer = "enhetsnummer",
                tema = Tema.BAR,
                oppgavetype = Oppgavetype.BehandleSak,
                saksId = "saksid",
                beskrivelse = "Oppgavetekst",
            )
        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost(OPPRETT_OPPGAVE_URL_V2),
                HttpMethod.POST,
                HttpEntity(opprettOppgave, headers),
            )
        assertThat(response.body?.melding)
            .contains("Feil ved opprettelse av oppgave.")
            .doesNotContain(ident, feilrespons)
        assertThat(response.body?.stacktrace).contains("Caused by:", feilrespons)
        assertThat(response.body?.status).isEqualTo(Ressurs.Status.FEILET)
        assertThat(response.statusCode).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR)

        val handlerLogger = loggingEvents.filter { it.loggerName == ApiExceptionHandler::class.java.name }
        assertThat(handlerLogger)
            .isNotEmpty
            .anySatisfy {
                assertThat(it.level).isEqualTo(Level.WARN)
                assertThat(it.formattedMessage).contains("[oppgave.opprettOppgave][Feil ved opprettelse av oppgave.]")
            }.allSatisfy {
                assertThat(it.formattedMessage).doesNotContain(ident, feilrespons)
                assertThat(it.throwableProxy).isNull()
            }
    }

    @Nested
    inner class OppdaterOppgaveNokkelordTest {
        private val request = OppdaterOppgaveNokkelordRequest(setOf("Kontrollsak", "EØS"), OppdaterOppgaveNokkelordRequest.Meta(7))
        private val url = "$OPPGAVE_URL/$OPPGAVE_ID/nokkelord"
        private val oppgaveUrl = "/api/v2/oppgaver/$OPPGAVE_ID"

        @BeforeEach
        fun brukSystemToken() {
            val clientId = UUID.randomUUID().toString()
            headers.setBearerAuth(
                MockOAuth2ServerInitializer.server
                    .issueToken(
                        issuerId = "azuread",
                        clientId = clientId,
                        DefaultOAuth2TokenCallback(
                            issuerId = "azuread",
                            subject = clientId,
                            audience = listOf("aud-localhost"),
                            claims = mapOf("oid" to clientId, "azp" to clientId, "roles" to listOf("access_as_application")),
                        ),
                    ).serialize(),
            )
        }

        @Test
        fun `skal patche kun nøkkelord og versjon via v2 uten å opprette eller hente oppgaven`() {
            stubFor(
                patch(urlEqualTo(oppgaveUrl))
                    .willReturn(okJson("""{"id":$OPPGAVE_ID,"meta":{"versjon":8},"nokkelord":["Kontrollsak","EØS"]}""")),
            )

            val response: ResponseEntity<Ressurs<OppgaveResponse>> =
                restTemplate.exchange(localhost(url), HttpMethod.PATCH, HttpEntity(request, headers))

            assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
            assertThat(response.body?.status).isEqualTo(Ressurs.Status.SUKSESS)
            assertThat(response.body?.data?.oppgaveId).isEqualTo(OPPGAVE_ID)
            verify(
                exactly(1),
                patchRequestedFor(urlEqualTo(oppgaveUrl))
                    .withHeader(HttpHeaders.AUTHORIZATION, equalTo("Bearer mock-m2m-token"))
                    .withHeader(HttpHeaders.CONTENT_TYPE, equalTo(MediaType.APPLICATION_JSON_VALUE))
                    .withRequestBody(equalToJson("""{"nokkelord":["Kontrollsak","EØS"],"meta":{"versjon":7}}""", true, false)),
            )
            verify(exactly(1), anyRequestedFor(anyUrl()))
        }

        @Test
        fun `skal videresende tomt nøkkelordsett for å fjerne alle nøkkelord`() {
            stubFor(patch(urlEqualTo(oppgaveUrl)).willReturn(aResponse().withStatus(204)))

            val response: ResponseEntity<Ressurs<OppgaveResponse>> =
                restTemplate.exchange(localhost(url), HttpMethod.PATCH, HttpEntity(request.copy(nokkelord = emptySet()), headers))

            assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
            verify(
                exactly(1),
                patchRequestedFor(urlEqualTo(oppgaveUrl))
                    .withRequestBody(equalToJson("""{"nokkelord":[],"meta":{"versjon":7}}""", true, false)),
            )
        }

        @ParameterizedTest
        @ValueSource(ints = [409, 400, 500])
        fun `skal returnere versjonskonflikt eller eksplisitt feil uten å opprette en ny oppgave`(status: Int) {
            stubFor(patch(urlEqualTo(oppgaveUrl)).willReturn(aResponse().withStatus(status).withBody("Feil fra oppgave")))

            val response: ResponseEntity<Ressurs<OppgaveResponse>> =
                restTemplate.exchange(localhost(url), HttpMethod.PATCH, HttpEntity(request, headers))

            assertThat(response.statusCode).isEqualTo(if (status == 409) HttpStatus.CONFLICT else HttpStatus.INTERNAL_SERVER_ERROR)
            assertThat(response.body?.status).isEqualTo(Ressurs.Status.FEILET)
            assertThat(response.body?.melding).contains("Feil ved oppdatering av nøkkelord for oppgave $OPPGAVE_ID", "Feil fra oppgave")
            verify(exactly(1), anyRequestedFor(anyUrl()))
        }

        @ParameterizedTest
        @ValueSource(
            strings = [
                """{"nokkelord":["Kontrollsak"]}""",
                """{"meta":{"versjon":7}}""",
                """{"nokkelord":[],"meta":{}}""",
                """{"nokkelord":[],"meta":null}""",
            ],
        )
        fun `skal avvise forespørsler som mangler påkrevde felt uten å kalle oppgave`(json: String) {
            headers.contentType = MediaType.APPLICATION_JSON

            val response: ResponseEntity<String> =
                restTemplate.exchange(localhost(url), HttpMethod.PATCH, HttpEntity(json, headers))

            assertThat(response.statusCode).isEqualTo(HttpStatus.BAD_REQUEST)
            verify(exactly(0), anyRequestedFor(anyUrl()))
        }
    }

    @Test
    fun `Ferdigstilling av oppgave som er alt ferdigstillt skal logge og returnerer 200 OK`() {
        stubFor(
            get("/api/v1/oppgaver/123").willReturn(
                okJson(
                    jsonMapper.writeValueAsString(
                        Oppgave(
                            id = 123,
                            status = StatusEnum.FERDIGSTILT,
                        ),
                    ),
                ),
            ),
        )

        verify(exactly(0), patchRequestedFor(urlEqualTo("/api/v1/oppgaver/123")))

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost("/api/oppgave/123/ferdigstill"),
                HttpMethod.PATCH,
                HttpEntity(null, headers),
            )

        assertThat(response.body?.data?.oppgaveId).isEqualTo(123)
        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
    }

    @Test
    fun `Ferdigstilling av oppgave som er feilregistrert skal generere en oppslagsfeil`() {
        stubFor(
            get("/api/v1/oppgaver/$OPPGAVE_ID").willReturn(
                okJson(
                    jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID, status = StatusEnum.FEILREGISTRERT)),
                ),
            ),
        )

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost("/api/oppgave/$OPPGAVE_ID/ferdigstill"),
                HttpMethod.PATCH,
                HttpEntity(null, headers),
            )

        assertThat(response.body?.melding).contains("Oppgave har status feilregistrert og kan ikke oppdateres")
        assertThat(response.statusCode).isEqualTo(HttpStatus.BAD_REQUEST)
    }

    @Test
    fun `Ferdigstilling av oppgave som er i status opprettet skal gjøre et patch kall mot oppgave med status FERDIGSTILL`() {
        stubFor(
            get("/api/v1/oppgaver/$OPPGAVE_ID").willReturn(
                okJson(
                    jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID, status = StatusEnum.OPPRETTET)),
                ),
            ),
        )

        stubFor(
            get(urlPathEqualTo("/users/testbruker"))
                .willReturn(
                    aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            """{
                                           "givenName": "Bob",
                                           "surname": "Burger",
                                           "id": "${UUID.randomUUID()}",
                                           "userPrincipalName": "Bob.Burger@nav.no",
                                           "onPremisesSamAccountName": "B857496",
                                           "streetAddress": "4415",
                                           "city": "Skien"
                                           }""",
                        ),
                ),
        )

        stubFor(
            patch(urlEqualTo("/api/v1/oppgaver/$OPPGAVE_ID"))
                .withRequestBody(matchingJsonPath("$.[?(@.status == 'FERDIGSTILT')]"))
                .willReturn(
                    aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            jsonMapper.writeValueAsBytes(
                                Oppgave(
                                    id = OPPGAVE_ID,
                                    status = StatusEnum.FERDIGSTILT,
                                ),
                            ),
                        ),
                ),
        )

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost("/api/oppgave/$OPPGAVE_ID/ferdigstill"),
                HttpMethod.PATCH,
                HttpEntity(null, headers),
            )

        assertThat(response.body?.melding).contains("ferdigstill OK")
        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `fordelOppgave skal tilordne oppgave til saksbehandler når saksbehandler er satt på requesten`(brukBody: Boolean) {
        val saksbehandlerId = "Z999999"
        stubFor(get(GET_OPPGAVE_URL).willReturn(okJson(jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID)))))
        stubFor(
            patch(urlEqualTo("/api/v1/oppgaver/$OPPGAVE_ID"))
                .willReturn(
                    aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody(gyldigOppgaveResponse("oppgave.json")),
                ),
        )

        stubFor(
            get(urlPathEqualTo("/users/testbruker"))
                .willReturn(
                    aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            """{
                                           "givenName": "Bob",
                                           "surname": "Burger",
                                           "id": "${UUID.randomUUID()}",
                                           "userPrincipalName": "Bob.Burger@nav.no",
                                           "onPremisesSamAccountName": "B857496",
                                           "streetAddress": "4415",
                                           "city": "Skien"
                                           }""",
                        ),
                ),
        )

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost(if (brukBody) "$OPPGAVE_URL/fordel" else "$OPPGAVE_URL/$OPPGAVE_ID/fordel?saksbehandler=$saksbehandlerId"),
                HttpMethod.POST,
                HttpEntity(if (brukBody) FordelOppgaveRequest(OPPGAVE_ID, saksbehandlerId) else null, headers),
            )

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(response.body?.melding).isEqualTo("Oppgaven ble tildelt saksbehandler $saksbehandlerId")
        assertThat(response.body?.data).isEqualTo(OppgaveResponse(oppgaveId = OPPGAVE_ID))
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `fordelOppgave skal tilbakestille tilordning på oppgave når saksbehandler ikke er satt på requesten`(brukBody: Boolean) {
        stubFor(get(GET_OPPGAVE_URL).willReturn(okJson(jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID)))))
        stubFor(
            patch(urlEqualTo("/api/v1/oppgaver/$OPPGAVE_ID"))
                .willReturn(
                    aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody(gyldigOppgaveResponse("oppgave.json")),
                ),
        )

        stubFor(
            get(urlPathEqualTo("/users/testbruker"))
                .willReturn(
                    aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            """{
                                           "givenName": "Bob",
                                           "surname": "Burger",
                                           "id": "${UUID.randomUUID()}",
                                           "userPrincipalName": "Bob.Burger@nav.no",
                                           "onPremisesSamAccountName": "B857496",
                                           "streetAddress": "4415",
                                           "city": "Skien"
                                           }""",
                        ),
                ),
        )

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost(if (brukBody) "$OPPGAVE_URL/fordel" else "$OPPGAVE_URL/$OPPGAVE_ID/fordel"),
                HttpMethod.POST,
                HttpEntity(if (brukBody) FordelOppgaveRequest(OPPGAVE_ID) else null, headers),
            )

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(response.body?.melding).isEqualTo("Fordeling på oppgaven ble tilbakestilt")
        assertThat(response.body?.data).isEqualTo(OppgaveResponse(oppgaveId = OPPGAVE_ID))
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `fordelOppgave skal returnere feil når oppgaven er ferdigstilt`(brukBody: Boolean) {
        stubFor(
            get(GET_OPPGAVE_URL).willReturn(
                okJson(
                    jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID, status = StatusEnum.FERDIGSTILT)),
                ),
            ),
        )
        stubFor(
            patch(urlEqualTo("/api/v1/oppgaver/$OPPGAVE_ID"))
                .willReturn(
                    aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody(gyldigOppgaveResponse("oppgave.json")),
                ),
        )

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost(if (brukBody) "$OPPGAVE_URL/fordel" else "$OPPGAVE_URL/$OPPGAVE_ID/fordel?saksbehandler=Z999999"),
                HttpMethod.POST,
                HttpEntity(if (brukBody) FordelOppgaveRequest(OPPGAVE_ID, "Z999999") else null, headers),
            )

        assertThat(response.statusCode).isEqualTo(HttpStatus.BAD_REQUEST)
        assertThat(response.body?.melding).isEqualTo("[Oppgave.fordel][Kan ikke fordele oppgave med id $OPPGAVE_ID som allerede er ferdigstilt]")
    }

    @Test
    fun `Skal hente oppgave basert på id`() {
        stubFor(get(GET_OPPGAVE_URL).willReturn(okJson(jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID)))))

        val response: ResponseEntity<Ressurs<Oppgave>> =
            restTemplate.exchange(localhost("/api/oppgave/$OPPGAVE_ID"), HttpMethod.GET, HttpEntity(null, headers))

        println(response.body)

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(response.body?.data?.id).isEqualTo(OPPGAVE_ID)
    }

    @Test
    fun `Endre enhet på mappe skal endre enhet og sette mappe til null hvis fjernMappeFraOppgave-flagg satt til true`() {
        stubFor(get("/api/v1/oppgaver/$OPPGAVE_ID").willReturn(okJson(gyldigOppgaveResponse("hentOppgave.json"))))

        stubFor(
            patch(urlEqualTo("/api/v1/oppgaver/$OPPGAVE_ID"))
                .withRequestBody(
                    WireMock.equalToJson("""{"id":315488374,"tildeltEnhetsnr": "4833","versjon":1,"mappeId":null,"tilordnetRessurs" : "NAV_1", "endretAvEnhetsnr": "4415"}"""),
                ).willReturn(
                    aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody(gyldigOppgaveResponse("ferdigstilt_oppgave.json")),
                ),
        )

        stubFor(
            get(urlPathEqualTo("/users/testbruker"))
                .willReturn(
                    aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            """{
                                           "givenName": "Bob",
                                           "surname": "Burger",
                                           "id": "${UUID.randomUUID()}",
                                           "userPrincipalName": "Bob.Burger@nav.no",
                                           "onPremisesSamAccountName": "B857496",
                                           "streetAddress": "4415",
                                           "city": "Skien"
                                           }""",
                        ),
                ),
        )

        val oppgave =
            Oppgave(
                aktoerId = "1234567891011",
                journalpostId = "1",
                beskrivelse = EKSTRA_BESKRIVELSE,
                tema = null,
            )

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost("$OPPGAVE_URL/$OPPGAVE_ID/enhet/4833?fjernMappeFraOppgave=true"),
                HttpMethod.PATCH,
                HttpEntity(oppgave, headers),
            )
        assertThat(response.body?.data?.oppgaveId).isEqualTo(OPPGAVE_ID)
        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
    }

    @Test
    fun `Endre enhet på mappe skal endre enhet og beholde mappe hvis fjernMappeFraOppgave-flagg satt til false`() {
        stubFor(get("/api/v1/oppgaver/$OPPGAVE_ID").willReturn(okJson(gyldigOppgaveResponse("hentOppgave.json"))))

        stubFor(
            patch(urlEqualTo("/api/v1/oppgaver/$OPPGAVE_ID"))
                .withRequestBody(
                    WireMock.equalToJson("""{"id":315488374,"tildeltEnhetsnr": "4833","versjon":1,"mappeId":1234, "tilordnetRessurs": "NAV_1", "endretAvEnhetsnr": "4415"}"""),
                ).willReturn(
                    aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody(gyldigOppgaveResponse("ferdigstilt_oppgave.json")),
                ),
        )

        stubFor(
            get(urlPathEqualTo("/users/testbruker"))
                .willReturn(
                    aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            """{
                                           "givenName": "Bob",
                                           "surname": "Burger",
                                           "id": "${UUID.randomUUID()}",
                                           "userPrincipalName": "Bob.Burger@nav.no",
                                           "onPremisesSamAccountName": "B857496",
                                           "streetAddress": "4415",
                                           "city": "Skien"
                                           }""",
                        ),
                ),
        )

        val oppgave =
            Oppgave(
                aktoerId = "1234567891011",
                journalpostId = "1",
                beskrivelse = EKSTRA_BESKRIVELSE,
                tema = null,
            )

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost("$OPPGAVE_URL/$OPPGAVE_ID/enhet/4833?fjernMappeFraOppgave=false"),
                HttpMethod.PATCH,
                HttpEntity(oppgave, headers),
            )
        assertThat(response.body?.data?.oppgaveId).isEqualTo(OPPGAVE_ID)
        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
    }

    @Test
    fun `Endre enhet på oppgave skal endre enhet og nullstille tilordnet ressurs hvis nullstillTilordnetRessurs-flagg er satt til true`() {
        // Arrange
        stubFor(get("/api/v1/oppgaver/$OPPGAVE_ID").willReturn(okJson(gyldigOppgaveResponse("hentOppgave.json"))))

        stubFor(
            patch(urlEqualTo("/api/v1/oppgaver/$OPPGAVE_ID"))
                .withRequestBody(
                    WireMock.equalToJson("""{"id":315488374,"tildeltEnhetsnr": "4833","versjon":1,"mappeId":1234, "tilordnetRessurs": null, "endretAvEnhetsnr": "4415"}"""),
                ).willReturn(
                    aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody(gyldigOppgaveResponse("ferdigstilt_oppgave.json")),
                ),
        )

        stubFor(
            get(urlPathEqualTo("/users/testbruker"))
                .willReturn(
                    aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            """{
                                           "givenName": "Bob",
                                           "surname": "Burger",
                                           "id": "${UUID.randomUUID()}",
                                           "userPrincipalName": "Bob.Burger@nav.no",
                                           "onPremisesSamAccountName": "B857496",
                                           "streetAddress": "4415",
                                           "city": "Skien"
                                           }""",
                        ),
                ),
        )

        val oppgave =
            Oppgave(
                aktoerId = "1234567891011",
                journalpostId = "1",
                beskrivelse = EKSTRA_BESKRIVELSE,
                tema = null,
            )

        // Act
        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost("$OPPGAVE_URL/$OPPGAVE_ID/enhet/4833?fjernMappeFraOppgave=false&nullstillTilordnetRessurs=true"),
                HttpMethod.PATCH,
                HttpEntity(oppgave, headers),
            )

        // Assert
        assertThat(response.body?.data?.oppgaveId).isEqualTo(OPPGAVE_ID)
        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
    }

    @Test
    fun `Endre enhet på mappe skal feile når oppgave returnerer bad request`() {
        stubFor(get("/api/v1/oppgaver/$OPPGAVE_ID").willReturn(okJson(gyldigOppgaveResponse("hentOppgave.json"))))

        stubFor(
            patch(urlEqualTo("/api/v1/oppgaver/$OPPGAVE_ID"))
                .withRequestBody(
                    WireMock.equalToJson("""{"id":315488374,"tildeltEnhetsnr": "4833","versjon":1,"mappeId":1234}"""),
                ).willReturn(
                    aResponse()
                        .withStatus(400)
                        .withHeader("Content-Type", "application/json")
                        .withBody(""""{uuid":"123","feilmelding":"Mappe finnes ikke for enhet"} """),
                ),
        )

        stubFor(
            get(urlPathEqualTo("/users/testbruker"))
                .willReturn(
                    aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            """{
                                           "givenName": "Bob",
                                           "surname": "Burger",
                                           "id": "${UUID.randomUUID()}",
                                           "userPrincipalName": "Bob.Burger@nav.no",
                                           "onPremisesSamAccountName": "B857496",
                                           "streetAddress": "4415",
                                           "city": "Skien"
                                           }""",
                        ),
                ),
        )

        val oppgave =
            Oppgave(
                aktoerId = "1234567891011",
                journalpostId = "1",
                beskrivelse = EKSTRA_BESKRIVELSE,
                tema = null,
            )

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost("$OPPGAVE_URL/$OPPGAVE_ID/enhet/4833?fjernMappeFraOppgave=false"),
                HttpMethod.PATCH,
                HttpEntity(oppgave, headers),
            )
        assertThat(response.statusCode).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR)
        assertThat(response.body?.melding).contains("[oppgave.byttEnhet][Feil ved bytte av enhet for oppgave for $OPPGAVE_ID")
        assertThat(response.body?.status).isEqualTo(Ressurs.Status.FEILET)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `Skal returnere 409 dersom man oppdaterer oppgave med feil versjon`(brukBody: Boolean) {
        stubFor(get("/api/v1/oppgaver/$OPPGAVE_ID").willReturn(okJson(gyldigOppgaveResponse("hentOppgave.json"))))
        stubFor(
            patch(urlEqualTo("/api/v1/oppgaver/$OPPGAVE_ID"))
                .willReturn(
                    aResponse()
                        .withStatus(409)
                        .withHeader("Content-Type", "application/json")
                        .withBody(""""{uuid":"123","feilmelding":"Versjonskonflikt ved forespørsel om endring av oppgave med id"} """),
                ),
        )

        val oppgave =
            Oppgave(
                aktoerId = "1234567891011",
                journalpostId = "1",
                beskrivelse = EKSTRA_BESKRIVELSE,
                tema = null,
            )

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost(if (brukBody) "$OPPGAVE_URL/fordel" else "$OPPGAVE_URL/$OPPGAVE_ID/fordel?saksbehandler=test123&versjon=1"),
                HttpMethod.POST,
                HttpEntity(if (brukBody) FordelOppgaveRequest(OPPGAVE_ID, "test123", versjon = 1) else oppgave, headers),
            )
        assertThat(response.statusCode).isEqualTo(HttpStatus.CONFLICT)
        assertThat(response.body?.status).isEqualTo(Ressurs.Status.FEILET)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `fordeling bruker versjon og enhet fra endretAvSaksbehandler`(brukBody: Boolean) {
        val saksbehandler = "Z999999"
        val endretAv = "syntetisk@example.invalid"
        stubFor(get(GET_OPPGAVE_URL).willReturn(okJson(jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID, versjon = 3)))))
        stubFor(patch(urlEqualTo(GET_OPPGAVE_URL)).willReturn(okJson(jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID)))))
        stubSaksbehandler(endretAv, "4415")

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost(
                    if (brukBody) {
                        "$OPPGAVE_URL/fordel"
                    } else {
                        "$OPPGAVE_URL/$OPPGAVE_ID/fordel?saksbehandler=$saksbehandler&versjon=3&endretAvSaksbehandler=$endretAv"
                    },
                ),
                HttpMethod.POST,
                HttpEntity(if (brukBody) FordelOppgaveRequest(OPPGAVE_ID, saksbehandler, 3, endretAv) else null, headers),
            )

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(response.body?.data).isEqualTo(OppgaveResponse(OPPGAVE_ID))
        verify(
            exactly(1),
            patchRequestedFor(urlEqualTo(GET_OPPGAVE_URL))
                .withRequestBody(matchingJsonPath("$.tilordnetRessurs", equalTo(saksbehandler)))
                .withRequestBody(matchingJsonPath("$.versjon", equalTo("3")))
                .withRequestBody(matchingJsonPath("$.endretAvEnhetsnr", equalTo("4415"))),
        )
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `body uten saksbehandler tilbakestiller fordeling med manglende eller null felt`(eksplisittNull: Boolean) {
        stubFor(get(GET_OPPGAVE_URL).willReturn(okJson(jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID, versjon = 3)))))
        stubFor(patch(urlEqualTo(GET_OPPGAVE_URL)).willReturn(okJson(jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID)))))
        stubSaksbehandler("testbruker", "4415")
        headers.contentType = MediaType.APPLICATION_JSON
        val body =
            if (eksplisittNull) {
                """{"oppgaveId":$OPPGAVE_ID,"saksbehandler":null,"versjon":null,"endretAvSaksbehandler":null}"""
            } else {
                """{"oppgaveId":$OPPGAVE_ID}"""
            }

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(localhost("$OPPGAVE_URL/fordel"), HttpMethod.POST, HttpEntity(body, headers))

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(response.body?.melding).isEqualTo("Fordeling på oppgaven ble tilbakestilt")
        verify(
            exactly(1),
            patchRequestedFor(urlEqualTo(GET_OPPGAVE_URL))
                .withRequestBody(matchingJsonPath("$.tilordnetRessurs", equalTo("")))
                .withRequestBody(matchingJsonPath("$.versjon", equalTo("3"))),
        )
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `tilbakestilling ignorerer endretAvSaksbehandler også med body`(brukBody: Boolean) {
        stubFor(get(GET_OPPGAVE_URL).willReturn(okJson(jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID, versjon = 3)))))
        stubFor(patch(urlEqualTo(GET_OPPGAVE_URL)).willReturn(okJson(jsonMapper.writeValueAsString(Oppgave(id = OPPGAVE_ID)))))
        stubSaksbehandler("testbruker", "4415")
        val endretAv = "skal-ikke-slaas-opp@example.invalid"

        val response: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost(if (brukBody) "$OPPGAVE_URL/fordel" else "$OPPGAVE_URL/$OPPGAVE_ID/fordel?versjon=3&endretAvSaksbehandler=$endretAv"),
                HttpMethod.POST,
                HttpEntity(if (brukBody) FordelOppgaveRequest(OPPGAVE_ID, versjon = 3, endretAvSaksbehandler = endretAv) else null, headers),
            )

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(response.body?.melding).isEqualTo("Fordeling på oppgaven ble tilbakestilt")
        verify(exactly(0), WireMock.getRequestedFor(urlPathEqualTo("/users/$endretAv")))
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `tilbakestilling gir samme feil med body som med gamle parametre`(ferdigstilt: Boolean) {
        val oppgave =
            Oppgave(
                id = OPPGAVE_ID,
                versjon = 3,
                status = if (ferdigstilt) StatusEnum.FERDIGSTILT else StatusEnum.OPPRETTET,
            )
        stubFor(get(GET_OPPGAVE_URL).willReturn(okJson(jsonMapper.writeValueAsString(oppgave))))

        val gammelResponse: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost("$OPPGAVE_URL/$OPPGAVE_ID/fordel?versjon=2"),
                HttpMethod.POST,
                HttpEntity(null, headers),
            )
        val nyResponse: ResponseEntity<Ressurs<OppgaveResponse>> =
            restTemplate.exchange(
                localhost("$OPPGAVE_URL/fordel"),
                HttpMethod.POST,
                HttpEntity(FordelOppgaveRequest(OPPGAVE_ID, versjon = 2), headers),
            )

        assertThat(nyResponse.statusCode).isEqualTo(if (ferdigstilt) HttpStatus.BAD_REQUEST else HttpStatus.CONFLICT)
        assertThat(nyResponse.statusCode).isEqualTo(gammelResponse.statusCode)
        assertThat(nyResponse.body?.melding).isEqualTo(gammelResponse.body?.melding)
        assertThat(nyResponse.body?.status).isEqualTo(Ressurs.Status.FEILET)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "{}",
            "{\"oppgaveId\":null}",
            "{\"oppgaveId\":\"syntetisk-ident\"}",
            "{\"oppgaveId\":315488374,\"versjon\":\"syntetisk-ident\"}",
            "{\"oppgaveId\":315488374,\"saksbehandler\":{}}",
        ],
    )
    fun `body-basert fordeling avviser manglende eller ugyldige felt`(body: String) {
        headers.contentType = MediaType.APPLICATION_JSON
        val response: ResponseEntity<Ressurs<Any>> =
            restTemplate.exchange(localhost("$OPPGAVE_URL/fordel"), HttpMethod.POST, HttpEntity(body, headers))

        assertThat(response.statusCode).isEqualTo(HttpStatus.BAD_REQUEST)
        assertThat(response.body?.status).isEqualTo(Ressurs.Status.FEILET)
    }

    @Test
    fun `body-basert fordeling krever token`() {
        headers.clear()
        headers.contentType = MediaType.APPLICATION_JSON
        val response: ResponseEntity<String> =
            restTemplate.exchange(
                localhost("$OPPGAVE_URL/fordel"),
                HttpMethod.POST,
                HttpEntity<String>(headers),
            )

        assertThat(response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    private fun stubSaksbehandler(
        id: String,
        enhet: String,
    ) {
        stubFor(
            get(urlPathEqualTo("/users/$id")).willReturn(
                okJson(
                    """{"id":"${UUID.randomUUID()}","givenName":"Test","surname":"Test","onPremisesSamAccountName":"Z999999","userPrincipalName":"syntetisk@example.invalid","streetAddress":"$enhet","city":"Skien"}""",
                ),
            ),
        )
    }

    private fun gyldigOppgaveResponse(filnavn: String): String =
        Files.readString(
            ClassPathResource("oppgave/$filnavn").file.toPath(),
            StandardCharsets.UTF_8,
        )

    companion object {
        private const val OPPGAVE_URL = "/api/oppgave"
        private const val OPPRETT_OPPGAVE_URL_V2 = "/api/oppgave/opprett"
        private const val OPPGAVE_ID = 315488374L
        private const val GET_OPPGAVER_URL =
            "/api/v1/oppgaver?aktoerId=1234567891011&tema=KON&oppgavetype=BEH_SAK&journalpostId=1&statuskategori=AAPEN"
        private const val GET_MAPPER_URL =
            "/api/v1/mapper?enhetsnr=1234567891011&opprettetFom=dcssdf&limit=50"
        private const val GET_OPPGAVE_URL = "/api/v1/oppgaver/$OPPGAVE_ID"
        private const val EKSTRA_BESKRIVELSE = " Ekstra beskrivelse"
    }
}
