package no.nav.familie.integrasjoner.saksbehandler

import io.swagger.v3.oas.annotations.Operation
import no.nav.familie.kontrakter.felles.Ressurs
import no.nav.familie.kontrakter.felles.saksbehandler.Saksbehandler
import no.nav.familie.kontrakter.felles.saksbehandler.SaksbehandlerGrupper
import no.nav.familie.kontrakter.felles.saksbehandler.SaksbehandlerRequest
import org.springframework.context.annotation.Profile
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping(value = ["/api/saksbehandler"])
@Profile("!e2e")
class SaksbehandlerController(
    private val saksbehandlerService: SaksbehandlerService,
) {
    @Operation(operationId = "hentSaksbehandler", description = "Henter saksbehandler med Azure-ID, e-post eller NAV-ident.")
    @PostMapping(consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun hentSaksbehandler(
        @RequestBody request: SaksbehandlerRequest,
    ): Ressurs<Saksbehandler> = hentSaksbehandler(request.navIdent)

    @Operation(operationId = "hentSaksbehandlerGammel", deprecated = true, description = "Bruk POST /api/saksbehandler.")
    @GetMapping(path = ["/{id}"])
    fun hentSaksbehandler(
        @PathVariable id: String,
    ): Ressurs<Saksbehandler> { // id kan være azure-id, e-post eller nav-ident
        return Ressurs.success(saksbehandlerService.hentSaksbehandler(id), "Hent saksbehandler OK")
    }

    @Operation(operationId = "hentSaksbehandlerGrupper", description = "Henter saksbehandlerens grupper med Azure-ID, e-post eller NAV-ident.")
    @PostMapping(path = ["/grupper"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun hentSaksbehandlerGrupper(
        @RequestBody request: SaksbehandlerRequest,
    ): Ressurs<SaksbehandlerGrupper> = hentSaksbehandlerGrupper(request.navIdent)

    @Operation(operationId = "hentSaksbehandlerGrupperGammel", deprecated = true, description = "Bruk POST /api/saksbehandler/grupper med identifikatoren i JSON-body.")
    @GetMapping(path = ["/{id}/grupper"])
    fun hentSaksbehandlerGrupper(
        @PathVariable id: String,
    ): Ressurs<SaksbehandlerGrupper> { // id kan være azure-id, e-post eller nav-ident
        return Ressurs.success(saksbehandlerService.hentGruppeneTilSaksbehandler(id), "Hent saksbehandler grupper OK")
    }
}
