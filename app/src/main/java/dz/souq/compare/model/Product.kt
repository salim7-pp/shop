package dz.souq.compare.model

/** مصدر العرض. */
enum class Source(val label: String) {
    OUEDKNISS("واد كنيس"),
    JUMIA("جوميا"),
    WEB("الويب وفيسبوك"),
}

/** عرض بيع واحد. السعر دائماً بالدينار الجزائري (دج)، أو null إن لم يُذكر. */
data class Product(
    val title: String,
    val price: Long?,
    val url: String,
    val source: Source,
    val imageUrl: String? = null,
    val seller: String? = null,
    val location: String? = null,
)

/** الترتيب الافتراضي: من الأرخص إلى الأغلى، والعروض بلا سعر في النهاية. */
val CHEAPEST_FIRST: Comparator<Product> =
    compareBy<Product, Long?>(nullsLast<Long>()) { it.price }.thenBy { it.title }
