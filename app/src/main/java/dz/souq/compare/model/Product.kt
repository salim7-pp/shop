package dz.souq.compare.model

/** مصدر العرض. (جوميا أُزيلت لأنها أغلقت نشاطها في الجزائر في فيفري 2026.) */
enum class Source(val label: String) {
    OUEDKNISS("واد كنيس"),
    WEB("متاجر وفيسبوك وإنستغرام"),
    FOREIGN("مصادر أجنبية"),
}

/**
 * عرض بيع واحد. السعر دائماً بالدينار الجزائري (دج)، أو null إن لم يُذكر.
 * للمصادر الأجنبية: price هو المقابل التقريبي بالدينار، و originalPrice هو السعر الأصلي (مثلاً "12.99 USD").
 */
data class Product(
    val title: String,
    val price: Long?,
    val url: String,
    val source: Source,
    val imageUrl: String? = null,
    val seller: String? = null,
    val location: String? = null,
    val originalPrice: String? = null,
)

/** الترتيب الافتراضي: من الأرخص إلى الأغلى، والعروض بلا سعر في النهاية. */
val CHEAPEST_FIRST: Comparator<Product> =
    compareBy<Product, Long?>(nullsLast<Long>()) { it.price }.thenBy { it.title }
