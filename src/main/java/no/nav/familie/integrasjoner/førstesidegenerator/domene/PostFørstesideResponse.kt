package no.nav.familie.integrasjoner.førstesidegenerator.domene

import com.fasterxml.jackson.annotation.JsonProperty

class PostFørstesideResponse(
    @param:JsonProperty("foersteside")
    val førsteside: ByteArray,
    @param:JsonProperty("loepenummer")
    val løpenummer: String? = null,
)
