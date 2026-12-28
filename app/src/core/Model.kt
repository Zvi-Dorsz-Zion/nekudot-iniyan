package il.nekudot.core

class Category(val id: Int, val name: String, val parentId: Int, val icon: String, val ord: Int, val cnt: Int) {
    val isGroup get() = parentId == 0
}

class City(val id: Int, val name: String, val region: String?, val cnt: Int, val lat: Double, val lng: Double, val tier: Int)

class Poi(
    val id: Int, val name: String, val alt: String?, val catId: Int, val grpId: Int, val sub: String?, val addr: String?,
    val cityId: Int, val lat: Double, val lng: Double, val phone1: String?, val web: String?, val hours: String?,
    val src: String?, val q: Double, val flags: Int, val uid: Long
) {
    val cityInferred get() = (flags and 1) != 0
}

class PhoneRow(val disp: String, val num: String, val kind: Int)

enum class Sort { RELEVANCE, DISTANCE, NAME }

class LatLng(val lat: Double, val lng: Double)

class Filters(
    val cityId: Int = 0, val catId: Int = 0, val grpId: Int = 0, val sub: String? = null,
    val hasPhone: Boolean = false, val radiusKm: Double = 0.0, val region: String? = null, val kosher: KosherFilter = KosherFilter()
) {
    fun copy(cityId: Int = this.cityId, catId: Int = this.catId, grpId: Int = this.grpId, sub: String? = this.sub,
             hasPhone: Boolean = this.hasPhone, radiusKm: Double = this.radiusKm, region: String? = this.region, kosher: KosherFilter = this.kosher) =
        Filters(cityId, catId, grpId, sub, hasPhone, radiusKm, region, kosher)
    val isEmpty get() = cityId == 0 && catId == 0 && grpId == 0 && sub == null && !hasPhone && radiusKm == 0.0 && region == null && !kosher.active
}

class Hit(val poi: Poi, val score: Double, val distM: Double)

class Interpretation(
    val cityId: Int, val cityName: String?, val catNames: List<String>, val nearMe: Boolean, val phone: String?,
    val fuzzy: Boolean, val tokens: List<String>,
    /** "near me" was asked for but the position is unknown */
    val needsLocation: Boolean = false
)

class SearchResult(val hits: List<Hit>, val limited: Boolean, val interpretation: Interpretation, val ms: Long)

/** kind: 0 business, 1 category / sub-category, 2 city, 3 recommended search */
class Suggestion(val text: String, val kind: Int, val poiId: Int, val detail: String?)

object Geo {
    fun distanceM(aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
        val r = 6371000.0
        val p1 = Math.toRadians(aLat)
        val p2 = Math.toRadians(bLat)
        val dp = p2 - p1
        val dl = Math.toRadians(bLng - aLng)
        val h = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2)
        return 2 * r * Math.asin(Math.min(1.0, Math.sqrt(h)))
    }

    fun formatDistance(m: Double): String = when {
        m < 0 -> ""
        m < 950 -> "${(Math.round(m / 10.0) * 10).toInt()} מ׳"
        m < 10000 -> String.format(java.util.Locale.US, "%.1f ק״מ", m / 1000.0)
        else -> "${Math.round(m / 1000.0)} ק״מ"
    }

    /** bounding box (minLat, maxLat, minLng, maxLng) around a centre */
    fun box(lat: Double, lng: Double, km: Double): DoubleArray {
        val dLat = km / 110.574
        val dLng = km / (111.320 * Math.cos(Math.toRadians(lat)))
        return doubleArrayOf(lat - dLat, lat + dLat, lng - dLng, lng + dLng)
    }
}

interface SqlSource {
    /** rows as strings (null stays null) */
    fun query(sql: String, args: Array<String>): List<Array<String?>>
}
