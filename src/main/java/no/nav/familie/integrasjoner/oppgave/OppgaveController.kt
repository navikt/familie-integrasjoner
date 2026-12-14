package no.nav.familie.integrasjoner.oppgave

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import no.nav.familie.kontrakter.felles.Ressurs
import no.nav.familie.kontrakter.felles.Ressurs.Companion.success
import no.nav.familie.kontrakter.felles.oppgave.FinnMappeRequest
import no.nav.familie.kontrakter.felles.oppgave.FinnMappeResponseDto
import no.nav.familie.kontrakter.felles.oppgave.FinnOppgaveRequest
import no.nav.familie.kontrakter.felles.oppgave.FinnOppgaveResponseDto
import no.nav.familie.kontrakter.felles.oppgave.FordelOppgaveRequest
import no.nav.familie.kontrakter.felles.oppgave.MappeDto
import no.nav.familie.kontrakter.felles.oppgave.OppdaterOppgaveNokkelordRequest
import no.nav.familie.kontrakter.felles.oppgave.Oppgave
import no.nav.familie.kontrakter.felles.oppgave.OppgaveResponse
import no.nav.familie.kontrakter.felles.oppgave.OpprettOppgaveRequest
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/oppgave")
class OppgaveController(
    private val oppgaveService: OppgaveService,
) {
    @GetMapping(path = ["/{oppgaveId}"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun hentOppgave(
        @PathVariable(name = "oppgaveId") oppgaveId: String,
    ): ResponseEntity<Ressurs<Oppgave>> {
        val oppgave = oppgaveService.hentOppgave(oppgaveId.toLong())
        return ResponseEntity.ok().body(success(oppgave, "Hent Oppgave OK"))
    }

    @PostMapping(path = ["/v4"])
    fun finnOppgaverV4(
        @RequestBody finnOppgaveRequest: FinnOppgaveRequest,
    ): Ressurs<FinnOppgaveResponseDto> = success(oppgaveService.finnOppgaver(finnOppgaveRequest))

    @GetMapping(path = ["/mappe/sok"])
    fun finnMapperV1(finnMappeRequest: FinnMappeRequest): Ressurs<FinnMappeResponseDto> = success(oppgaveService.finnMapper(finnMappeRequest))

    @GetMapping(path = ["/mappe/finn/{enhetNr}"])
    fun finnMapper(
        @PathVariable enhetNr: String,
    ): Ressurs<List<MappeDto>> = success(oppgaveService.finnMapper(enhetNr))

    @Operation(
        operationId = "fordelOppgave",
        description =
            "Fordeler oppgaven til saksbehandler eller tilbakestiller den dersom saksbehandler mangler eller er null.",
    )
    @PostMapping(path = ["/fordel"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun fordelOppgave(
        @RequestBody request: FordelOppgaveRequest,
    ): ResponseEntity<Ressurs<OppgaveResponse>> = fordelOppgave(request.oppgaveId, request.saksbehandler, request.versjon, request.endretAvSaksbehandler)

    @Operation(operationId = "fordelOppgaveGammel", deprecated = true, description = "Bruk POST /api/oppgave/fordel")
    @PostMapping(path = ["/{oppgaveId}/fordel"])
    fun fordelOppgave(
        @PathVariable(name = "oppgaveId") oppgaveId: Long,
        @RequestParam("saksbehandler") saksbehandler: String?,
        @RequestParam("versjon") versjon: Int?,
        @RequestParam("endretAvSaksbehandler") endretAvSaksbehandler: String?,
    ): ResponseEntity<Ressurs<OppgaveResponse>> {
        if (saksbehandler == null) {
            oppgaveService.tilbakestillFordelingPåOppgave(oppgaveId, versjon)
        } else {
            oppgaveService.fordelOppgave(oppgaveId, saksbehandler, versjon, endretAvSaksbehandler)
        }

        return ResponseEntity.ok(
            success(
                OppgaveResponse(oppgaveId = oppgaveId),
                if (saksbehandler !== null) {
                    "Oppgaven ble tildelt saksbehandler $saksbehandler"
                } else {
                    "Fordeling på oppgaven ble tilbakestilt"
                },
            ),
        )
    }

    @PatchMapping(consumes = [MediaType.APPLICATION_JSON_VALUE], path = ["/{oppgaveId}/oppdater"])
    fun patchOppgave(
        @RequestBody oppgave: Oppgave,
    ): ResponseEntity<Ressurs<OppgaveResponse>> {
        val oppgaveId = oppgaveService.patchOppgave(oppgave)
        return ResponseEntity.ok().body(success(OppgaveResponse(oppgaveId = oppgaveId), "Oppdatering av oppgave OK"))
    }

    @Operation(
        description =
            "Erstatter alle nøkkelord på oppgaven via oppgave-api v2 med systemautentisering. Et tomt sett fjerner alle nøkkelord. " +
                "Andre oppgavefelt beholdes. meta.versjon må være oppgavens gjeldende versjon, ellers returneres 409 Conflict.",
    )
    @PatchMapping(consumes = [MediaType.APPLICATION_JSON_VALUE], path = ["/{oppgaveId}/nokkelord"])
    fun oppdaterOppgaveNokkelord(
        @PathVariable oppgaveId: Long,
        @RequestBody request: OppdaterOppgaveNokkelordRequest,
    ): ResponseEntity<Ressurs<OppgaveResponse>> {
        oppgaveService.oppdaterOppgaveNokkelord(oppgaveId, request)
        return ResponseEntity.ok(success(OppgaveResponse(oppgaveId = oppgaveId), "Oppdatering av nøkkelord OK"))
    }

    @PostMapping(consumes = [MediaType.APPLICATION_JSON_VALUE], path = ["/opprett"])
    fun opprettOppgaveV2(
        @RequestBody oppgave: OpprettOppgaveRequest,
    ): ResponseEntity<Ressurs<OppgaveResponse>> {
        val oppgaveId = oppgaveService.opprettOppgave(oppgave)
        return ResponseEntity
            .status(HttpStatus.CREATED)
            .body(success(OppgaveResponse(oppgaveId = oppgaveId), "Opprett oppgave OK"))
    }

    @PatchMapping(path = ["/{oppgaveId}/ferdigstill"])
    fun ferdigstillOppgave(
        @PathVariable(name = "oppgaveId") oppgaveId: Long,
        @RequestParam(name = "versjon") versjon: Int?,
    ): ResponseEntity<Ressurs<OppgaveResponse>> {
        oppgaveService.ferdigstill(oppgaveId, versjon)
        return ResponseEntity.ok(success(OppgaveResponse(oppgaveId = oppgaveId), "ferdigstill OK"))
    }

    @Operation(description = "Flytter oppgaven fra en enhet til en annen enhet.")
    @PatchMapping(path = ["/{oppgaveId}/enhet/{enhet}"])
    fun tilordneOppgaveNyEnhet(
        @Parameter(description = "Oppgavens id")
        @PathVariable(name = "oppgaveId")
        oppgaveId: Long,
        @Parameter(description = "Enhet oppgaven skal flytte til")
        @PathVariable(name = "enhet")
        enhet: String,
        @Parameter(description = "Settes til true hvis man ønsker å flytte en oppgave uten å ta med seg mappa opp på oppgaven. Noen mapper hører spesifikt til en enhet, og man får da ikke flyttet oppgaven uten at mappen fjernes ")
        @RequestParam(name = "fjernMappeFraOppgave")
        fjernMappeFraOppgave: Boolean,
        @Parameter(description = "Settes til true hvis man ønsker å nullstille tilordnet ressurs etter at enheten er endret.")
        @RequestParam(name = "nullstillTilordnetRessurs")
        nullstillTilordnetRessurs: Boolean = false,
        @Parameter(description = "Vil feile med 409 Conflict dersom versjonen ikke stemmer overens med oppgavesystemets versjon")
        @RequestParam(name = "versjon")
        versjon: Int?,
        @Parameter(description = "Settes til en spesifikk mappe hvis man ønsker å flytte en oppgave til en annen mappe samtidig som man flytter på enheten. Overstyrer fjernMappeFraOppgave hvis det også settes til true.")
        @RequestParam(name = "mappeId")
        mappeId: Long?,
    ): ResponseEntity<Ressurs<OppgaveResponse>> {
        oppgaveService.tilordneEnhetOgNullstillTilordnetRessurs(oppgaveId, enhet, fjernMappeFraOppgave, nullstillTilordnetRessurs, versjon, mappeId)
        return ResponseEntity.ok().body(success(OppgaveResponse(oppgaveId = oppgaveId), "Oppdatering av oppgave OK"))
    }
}
