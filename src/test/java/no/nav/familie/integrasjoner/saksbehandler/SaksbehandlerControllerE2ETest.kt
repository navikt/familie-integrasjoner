package no.nav.familie.integrasjoner.saksbehandler

import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class SaksbehandlerControllerE2ETest {
    @Test
    fun `E2E-oppslag støtter både gammel og ny rute`() {
        val mockMvc = MockMvcBuilders.standaloneSetup(SaksbehandlerControllerE2E()).build()

        mockMvc
            .perform(get("/api/saksbehandler/Z999999"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.navIdent").value("Z999999"))

        mockMvc
            .perform(
                post("/api/saksbehandler")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"navIdent":"Z999999"}"""),
            ).andExpect(status().isOk)
            .andExpect(jsonPath("$.data.navIdent").value("Z999999"))
    }
}
