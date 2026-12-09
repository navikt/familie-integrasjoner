package no.nav.familie.integrasjoner.client.rest

import io.mockk.every
import io.mockk.mockk
import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.integrasjoner.felles.OppslagException
import no.nav.familie.integrasjoner.geografisktilknytning.PdlHentGeografiskTilknytning
import no.nav.familie.integrasjoner.personopplysning.PdlGeografiskTilknytningNotFoundException
import no.nav.familie.integrasjoner.personopplysning.internal.PdlResponse
import no.nav.familie.kontrakter.felles.Tema
import no.nav.familie.kontrakter.felles.jsonMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.core.ParameterizedTypeReference
import org.springframework.http.HttpStatus
import org.springframework.web.client.RestClient
import tools.jackson.module.kotlin.readValue
import java.net.URI

class PdlRestClientTest {
    private val restClient: RestClient = mockk(relaxed = true)
    private val restClientBuilder: RestClient.Builder = mockk()
    private val requestBodyUriSpec: RestClient.RequestBodyUriSpec = mockk()
    private val requestBodySpec: RestClient.RequestBodySpec = mockk()
    private val responseSpec: RestClient.ResponseSpec = mockk()
    private val factory: EntraIDRestClientFactory =
        mockk {
            every { lagHybridRestKlient(any(), any()) } returns restClient
        }

    init {
        every { restClient.mutate() } returns restClientBuilder
        every { restClientBuilder.requestFactory(any()) } returns restClientBuilder
        every { restClientBuilder.build() } returns restClient
    }

    private val pdlRestClient: PdlRestClient =
        PdlRestClient(
            pdlBaseUrl = URI.create("http://pdl"),
            scope = "dummy-scope",
            entraIDRestClientFactory = factory,
        )

    @Test
    fun `skal parse harUnathorizedFeil`() {
        val response: PdlResponse<PdlHentGeografiskTilknytning> = jsonMapper.readValue<PdlResponse<PdlHentGeografiskTilknytning>>(jsonFeilmelding)

        assertThat(response.harUnauthorizedFeil()).isTrue()
        val detaljertFeilmeldingFraPdl = response.errors?.joinToString { it.extensions.toString() }
        assertThat(detaljertFeilmeldingFraPdl).contains("adressebeskyttelse_strengt_fortrolig_adresse")
    }

    @Nested
    inner class HentAdressebeskyttelse {
        @Test
        fun `skal kaste OppslagException hvis kall mot PDL feiler`() {
            every { responseSpec.body(any<Class<*>>()) } throws RuntimeException("Noe gikk galt")

            val oppslagException =
                assertThrows<OppslagException> {
                    pdlRestClient.hentAdressebeskyttelse("12345678910", Tema.BAR)
                }

            assertThat(oppslagException.message).isEqualTo("Feil ved henting av adressebeskyttelse")
            assertThat(oppslagException.kilde).isEqualTo("PdlRestClient.hentAdressebeskyttelse")
            assertThat(oppslagException.level).isEqualTo(OppslagException.Level.MEDIUM)
            assertThat(oppslagException.httpStatus).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR)
        }
    }

    @Nested
    inner class HentGeografiskTilknytning {
        @Test
        fun `skal kaste PdlGeografiskTilknytningNotFoundException hvis personen mangler geografisk tilknytning i PDL`() {
            every { restClient.post() } returns requestBodyUriSpec
            every { requestBodyUriSpec.uri(any<URI>()) } returns requestBodySpec
            every { requestBodySpec.header(any<String>(), *anyVararg<String>()) } returns requestBodySpec
            every { requestBodySpec.body(any<Any>()) } returns requestBodySpec
            every { requestBodySpec.retrieve() } returns responseSpec
            every { responseSpec.hint(any(), any()) } returns responseSpec
            every { responseSpec.body(any<ParameterizedTypeReference<PdlResponse<PdlHentGeografiskTilknytning>>>()) } returns
                PdlResponse(data = PdlHentGeografiskTilknytning(hentGeografiskTilknytning = null), errors = null, extensions = null)

            assertThrows<PdlGeografiskTilknytningNotFoundException> {
                pdlRestClient.hentGeografiskTilknytning("12345678910", Tema.BAR)
            }
        }
    }

    val jsonFeilmelding =
        """
        {
          "errors": [
            {
              "message": "Ikke tilgang til å se person",
              "locations": [
                {
                  "line": 2,
                  "column": 5
                }
              ],
              "path": [
                "hentPerson"
              ],
              "extensions": {
                "code": "unauthorized",
                "details": {
                  "type": "abac-deny",
                  "cause": "cause-0001-manglerrolle",
                  "policy": "adressebeskyttelse_strengt_fortrolig_adresse"
                },
                "classification": "ExecutionAborted"
              }
            }
          ],
          "data": {
            "hentPerson": null
          }
        }

        """.trimIndent()
}
