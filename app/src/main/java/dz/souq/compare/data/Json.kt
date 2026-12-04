package dz.souq.compare.data

import org.json.JSONObject

const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

/** يقرأ نصاً من JSON، ويعيد null إن كان غائباً أو null أو فارغاً. */
fun JSONObject.str(key: String): String? =
    if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() && it != "null" }

/** يقرأ رقماً من JSON، ويعيد null إن كان غائباً أو غير رقمي. */
fun JSONObject.num(key: String): Double? =
    if (isNull(key)) null else optDouble(key, Double.NaN).takeIf { !it.isNaN() }
