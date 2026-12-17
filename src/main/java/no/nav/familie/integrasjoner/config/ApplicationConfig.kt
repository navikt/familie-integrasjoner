package no.nav.familie.integrasjoner.config

import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import no.nav.familie.log.NavSystemtype
import no.nav.familie.log.filter.LogFilter
import no.nav.familie.log.filter.RequestTimeFilter
import no.nav.familie.sikkerhet.context.FamilieFellesSpringSecurityKonfigurasjon
import org.slf4j.LoggerFactory
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.Import
import org.springframework.scheduling.annotation.EnableScheduling

@SpringBootConfiguration
@ComponentScan(
    "no.nav.familie.integrasjoner",
    "no.nav.familie.metrikker",
    "no.nav.familie.unleash",
    "no.nav.familie.felles.tokenklient.entraid",
    "no.nav.familie.felles.tokenklient.tokenx",
)
@ConfigurationPropertiesScan
@EnableScheduling
@Import(FamilieFellesSpringSecurityKonfigurasjon::class)
class ApplicationConfig {
    private val logger = LoggerFactory.getLogger(ApplicationConfig::class.java)

    @Bean
    fun logFilter(): FilterRegistrationBean<LogFilter> {
        logger.info("Registering LogFilter filter")
        val filterRegistration = FilterRegistrationBean<LogFilter>()
        filterRegistration.setFilter(LogFilter(systemtype = NavSystemtype.NAV_INTEGRASJON))
        filterRegistration.order = 1
        return filterRegistration
    }

    @Bean
    fun requestTimeFilter(): FilterRegistrationBean<RequestTimeFilter> {
        logger.info("Registering RequestTimeFilter filter")
        val filterRegistration = FilterRegistrationBean<RequestTimeFilter>()
        filterRegistration.setFilter(
            object : RequestTimeFilter() {
                override fun doFilter(
                    servletRequest: ServletRequest,
                    servletResponse: ServletResponse,
                    filterChain: FilterChain,
                ) {
                    val request = servletRequest as HttpServletRequest
                    val uri = request.requestURI.removePrefix(request.contextPath)
                    if (!uri.startsWith("/api/saksbehandler/")) {
                        super.doFilter(request, servletResponse, filterChain)
                        return
                    }

                    val loggSti = if (uri.endsWith("/grupper")) "/api/saksbehandler/{id}/grupper" else "/api/saksbehandler/{id}"
                    val requestForLogging =
                        object : HttpServletRequestWrapper(request) {
                            override fun getRequestURI(): String = loggSti
                        }
                    super.doFilter(requestForLogging, servletResponse) { _, response -> filterChain.doFilter(request, response) }
                }
            },
        )
        filterRegistration.order = 2
        return filterRegistration
    }
}
