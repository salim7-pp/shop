package dz.souq.compare.model

/** مصدر العرض. (جوميا أُزيلت لأنها أغلقت نشاطها في الجزائر في فيفري 2026.) */
enum class Source(val label: String) {
    OUEDKNISS("واد كنيس"),
    WEB("متاجر وفيسبوك وإنستغرام"),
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
