package io.vaxcer.it.m6

import io.vaxcer.core.ConditionalOnProperty
import io.vaxcer.core.ConfigurationProperties
import io.vaxcer.core.Profile
import io.vaxcer.core.Service
import io.vaxcer.core.Value
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.RestController

class M6App

@ConfigurationProperties("shop")
data class ShopProperties(
    val name: String,
    val currency: String = "USD",
    val discountRate: Double = 0.0,
    val categories: List<String> = emptyList(),
)

interface PriceFormatter {
    fun format(amount: Long): String
}

@Service
@Profile("!premium")
class PlainFormatter(private val props: ShopProperties) : PriceFormatter {
    override fun format(amount: Long) = "$amount ${props.currency}"
}

@Service
@Profile("premium")
class FancyFormatter(private val props: ShopProperties) : PriceFormatter {
    override fun format(amount: Long) = "* $amount ${props.currency} *"
}

@Service
@ConditionalOnProperty("shop.beta.enabled")
class BetaFeature

@RestController
class ShopInfoController(
    private val props: ShopProperties,
    private val formatter: PriceFormatter,
    private val beta: BetaFeature?,
    @Value("\${shop.motto:no motto}") private val motto: String,
) {
    @GetMapping("/shop/info")
    suspend fun info(): Map<String, Any?> = mapOf(
        "name" to props.name,
        "discount" to props.discountRate,
        "categories" to props.categories,
        "price" to formatter.format(1000),
        "beta" to (beta != null),
        "motto" to motto,
    )
}
