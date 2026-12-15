package no.nav.familie.integrasjoner.config

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.mock.http.MockHttpInputMessage

class ApiExceptionHandlerTest {
    @Test
    fun `parsefeil logges uten innsendte verdier`() {
        val markør = "syntetisk-personidentifikator"
        val feil =
            HttpMessageNotReadableException(
                "Kunne ikke lese verdien $markør",
                IllegalArgumentException("Ugyldig verdi $markør"),
                MockHttpInputMessage(ByteArray(0)),
            )
        val logger = LoggerFactory.getLogger(ApiExceptionHandler::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)

        try {
            ApiExceptionHandler().handleHttpMessageNotReadableException(feil)

            assertThat(appender.list)
                .isNotEmpty
                .allSatisfy {
                    assertThat(it.formattedMessage).doesNotContain(markør)
                    assertThat(it.throwableProxy).isNull()
                }
        } finally {
            logger.detachAppender(appender)
            appender.stop()
        }
    }
}
