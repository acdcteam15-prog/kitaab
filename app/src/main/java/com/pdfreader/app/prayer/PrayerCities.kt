package com.pdfreader.app.prayer

/** A city of the offline list: names, place, time zone and the method most used there. */
class PrayerCity(val ar: String, val en: String, val lat: Double, val lng: Double, val tz: String, val method: String) {
    /** The name in the app language. */
    val label: String get() = if (com.pdfreader.app.ui.base.L.isAr()) ar else en
}

object PrayerCities {
    val all: List<PrayerCity> = listOf(
        PrayerCity("أبوظبي", "Abu Dhabi", 24.4539, 54.3773, "Asia/Dubai", "uae"),
        PrayerCity("دبي", "Dubai", 25.2048, 55.2708, "Asia/Dubai", "uae"),
        PrayerCity("الشارقة", "Sharjah", 25.3463, 55.4209, "Asia/Dubai", "uae"),
        PrayerCity("عجمان", "Ajman", 25.4052, 55.5136, "Asia/Dubai", "uae"),
        PrayerCity("أم القيوين", "Umm Al Quwain", 25.5647, 55.5552, "Asia/Dubai", "uae"),
        PrayerCity("رأس الخيمة", "Ras Al Khaimah", 25.7895, 55.9432, "Asia/Dubai", "uae"),
        PrayerCity("الفجيرة", "Fujairah", 25.1288, 56.3265, "Asia/Dubai", "uae"),
        PrayerCity("العين", "Al Ain", 24.2075, 55.7447, "Asia/Dubai", "uae"),
        PrayerCity("الظفرة (مدينة زايد)", "Madinat Zayed", 23.6522, 53.7036, "Asia/Dubai", "uae"),
        PrayerCity("خورفكان", "Khor Fakkan", 25.3386, 56.3569, "Asia/Dubai", "uae"),
        PrayerCity("دبا الحصن", "Dibba Al Hisn", 25.6184, 56.2729, "Asia/Dubai", "uae"),
        PrayerCity("مكة المكرمة", "Mecca", 21.3891, 39.8579, "Asia/Riyadh", "makkah"),
        PrayerCity("المدينة المنورة", "Medina", 24.5247, 39.5692, "Asia/Riyadh", "makkah"),
        PrayerCity("الرياض", "Riyadh", 24.7136, 46.6753, "Asia/Riyadh", "makkah"),
        PrayerCity("جدة", "Jeddah", 21.4858, 39.1925, "Asia/Riyadh", "makkah"),
        PrayerCity("الدمام", "Dammam", 26.4207, 50.0888, "Asia/Riyadh", "makkah"),
        PrayerCity("الطائف", "Taif", 21.2703, 40.4158, "Asia/Riyadh", "makkah"),
        PrayerCity("أبها", "Abha", 18.2164, 42.5053, "Asia/Riyadh", "makkah"),
        PrayerCity("تبوك", "Tabuk", 28.3838, 36.5550, "Asia/Riyadh", "makkah"),
        PrayerCity("بريدة", "Buraydah", 26.3260, 43.9750, "Asia/Riyadh", "makkah"),
        PrayerCity("مسقط", "Muscat", 23.5880, 58.3829, "Asia/Muscat", "gulf"),
        PrayerCity("صلالة", "Salalah", 17.0151, 54.0924, "Asia/Muscat", "gulf"),
        PrayerCity("الدوحة", "Doha", 25.2854, 51.5310, "Asia/Qatar", "qatar"),
        PrayerCity("المنامة", "Manama", 26.2285, 50.5860, "Asia/Bahrain", "gulf"),
        PrayerCity("مدينة الكويت", "Kuwait City", 29.3759, 47.9774, "Asia/Kuwait", "kuwait"),
        PrayerCity("بغداد", "Baghdad", 33.3152, 44.3661, "Asia/Baghdad", "mwl"),
        PrayerCity("البصرة", "Basra", 30.5085, 47.7804, "Asia/Baghdad", "mwl"),
        PrayerCity("الموصل", "Mosul", 36.3350, 43.1189, "Asia/Baghdad", "mwl"),
        PrayerCity("أربيل", "Erbil", 36.1911, 44.0092, "Asia/Baghdad", "mwl"),
        PrayerCity("دمشق", "Damascus", 33.5138, 36.2765, "Asia/Damascus", "mwl"),
        PrayerCity("حلب", "Aleppo", 36.2021, 37.1343, "Asia/Damascus", "mwl"),
        PrayerCity("بيروت", "Beirut", 33.8938, 35.5018, "Asia/Beirut", "mwl"),
        PrayerCity("عمّان", "Amman", 31.9454, 35.9284, "Asia/Amman", "mwl"),
        PrayerCity("القدس", "Jerusalem", 31.7683, 35.2137, "Asia/Jerusalem", "mwl"),
        PrayerCity("غزة", "Gaza", 31.5017, 34.4668, "Asia/Gaza", "mwl"),
        PrayerCity("رام الله", "Ramallah", 31.9038, 35.2034, "Asia/Hebron", "mwl"),
        PrayerCity("صنعاء", "Sanaa", 15.3694, 44.1910, "Asia/Aden", "makkah"),
        PrayerCity("عدن", "Aden", 12.7855, 45.0187, "Asia/Aden", "makkah"),
        PrayerCity("القاهرة", "Cairo", 30.0444, 31.2357, "Africa/Cairo", "egypt"),
        PrayerCity("الإسكندرية", "Alexandria", 31.2001, 29.9187, "Africa/Cairo", "egypt"),
        PrayerCity("أسوان", "Aswan", 24.0889, 32.8998, "Africa/Cairo", "egypt"),
        PrayerCity("الخرطوم", "Khartoum", 15.5007, 32.5599, "Africa/Khartoum", "egypt"),
        PrayerCity("طرابلس", "Tripoli", 32.8872, 13.1913, "Africa/Tripoli", "egypt"),
        PrayerCity("بنغازي", "Benghazi", 32.1167, 20.0667, "Africa/Tripoli", "egypt"),
        PrayerCity("تونس", "Tunis", 36.8065, 10.1815, "Africa/Tunis", "mwl"),
        PrayerCity("الجزائر", "Algiers", 36.7538, 3.0588, "Africa/Algiers", "mwl"),
        PrayerCity("الرباط", "Rabat", 34.0209, -6.8416, "Africa/Casablanca", "mwl"),
        PrayerCity("الدار البيضاء", "Casablanca", 33.5731, -7.5898, "Africa/Casablanca", "mwl"),
        PrayerCity("مراكش", "Marrakesh", 31.6295, -7.9811, "Africa/Casablanca", "mwl"),
        PrayerCity("نواكشوط", "Nouakchott", 18.0735, -15.9582, "Africa/Nouakchott", "mwl"),
        PrayerCity("مقديشو", "Mogadishu", 2.0469, 45.3182, "Africa/Mogadishu", "mwl"),
        PrayerCity("جيبوتي", "Djibouti", 11.5721, 43.1456, "Africa/Djibouti", "mwl"),
        PrayerCity("أديس أبابا", "Addis Ababa", 9.0301, 38.7400, "Africa/Addis_Ababa", "mwl"),
        PrayerCity("نيروبي", "Nairobi", -1.2921, 36.8219, "Africa/Nairobi", "mwl"),
        PrayerCity("دار السلام", "Dar es Salaam", -6.7924, 39.2083, "Africa/Dar_es_Salaam", "mwl"),
        PrayerCity("لاغوس", "Lagos", 6.5244, 3.3792, "Africa/Lagos", "mwl"),
        PrayerCity("كانو", "Kano", 12.0022, 8.5920, "Africa/Lagos", "mwl"),
        PrayerCity("داكار", "Dakar", 14.7167, -17.4677, "Africa/Dakar", "mwl"),
        PrayerCity("باماكو", "Bamako", 12.6392, -8.0029, "Africa/Bamako", "mwl"),
        PrayerCity("أكرا", "Accra", 5.6037, -0.1870, "Africa/Accra", "mwl"),
        PrayerCity("جوهانسبرغ", "Johannesburg", -26.2041, 28.0473, "Africa/Johannesburg", "mwl"),
        PrayerCity("كيب تاون", "Cape Town", -33.9249, 18.4241, "Africa/Johannesburg", "mwl"),
        PrayerCity("إسطنبول", "Istanbul", 41.0082, 28.9784, "Europe/Istanbul", "turkey"),
        PrayerCity("أنقرة", "Ankara", 39.9334, 32.8597, "Europe/Istanbul", "turkey"),
        PrayerCity("إزمير", "Izmir", 38.4237, 27.1428, "Europe/Istanbul", "turkey"),
        PrayerCity("طهران", "Tehran", 35.6892, 51.3890, "Asia/Tehran", "mwl"),
        PrayerCity("مشهد", "Mashhad", 36.2605, 59.6168, "Asia/Tehran", "mwl"),
        PrayerCity("كابول", "Kabul", 34.5553, 69.2075, "Asia/Kabul", "karachi"),
        PrayerCity("إسلام آباد", "Islamabad", 33.6844, 73.0479, "Asia/Karachi", "karachi"),
        PrayerCity("كراتشي", "Karachi", 24.8607, 67.0011, "Asia/Karachi", "karachi"),
        PrayerCity("لاهور", "Lahore", 31.5204, 74.3587, "Asia/Karachi", "karachi"),
        PrayerCity("بيشاور", "Peshawar", 34.0151, 71.5249, "Asia/Karachi", "karachi"),
        PrayerCity("دلهي", "Delhi", 28.6139, 77.2090, "Asia/Kolkata", "karachi"),
        PrayerCity("مومباي", "Mumbai", 19.0760, 72.8777, "Asia/Kolkata", "karachi"),
        PrayerCity("حيدر آباد", "Hyderabad", 17.3850, 78.4867, "Asia/Kolkata", "karachi"),
        PrayerCity("دكا", "Dhaka", 23.8103, 90.4125, "Asia/Dhaka", "karachi"),
        PrayerCity("كولومبو", "Colombo", 6.9271, 79.8612, "Asia/Colombo", "karachi"),
        PrayerCity("كاتماندو", "Kathmandu", 27.7172, 85.3240, "Asia/Kathmandu", "karachi"),
        PrayerCity("تاشكنت", "Tashkent", 41.2995, 69.2401, "Asia/Tashkent", "mwl"),
        PrayerCity("باكو", "Baku", 40.4093, 49.8671, "Asia/Baku", "mwl"),
        PrayerCity("ألماتي", "Almaty", 43.2220, 76.8512, "Asia/Almaty", "mwl"),
        PrayerCity("موسكو", "Moscow", 55.7558, 37.6173, "Europe/Moscow", "mwl"),
        PrayerCity("قازان", "Kazan", 55.7887, 49.1221, "Europe/Moscow", "mwl"),
        PrayerCity("كوالالمبور", "Kuala Lumpur", 3.1390, 101.6869, "Asia/Kuala_Lumpur", "singapore"),
        PrayerCity("سنغافورة", "Singapore", 1.3521, 103.8198, "Asia/Singapore", "singapore"),
        PrayerCity("جاكرتا", "Jakarta", -6.2088, 106.8456, "Asia/Jakarta", "singapore"),
        PrayerCity("سورابايا", "Surabaya", -7.2575, 112.7521, "Asia/Jakarta", "singapore"),
        PrayerCity("بروناي", "Bandar Seri Begawan", 4.9031, 114.9398, "Asia/Brunei", "singapore"),
        PrayerCity("مانيلا", "Manila", 14.5995, 120.9842, "Asia/Manila", "mwl"),
        PrayerCity("بانكوك", "Bangkok", 13.7563, 100.5018, "Asia/Bangkok", "mwl"),
        PrayerCity("بكين", "Beijing", 39.9042, 116.4074, "Asia/Shanghai", "mwl"),
        PrayerCity("شنغهاي", "Shanghai", 31.2304, 121.4737, "Asia/Shanghai", "mwl"),
        PrayerCity("هونغ كونغ", "Hong Kong", 22.3193, 114.1694, "Asia/Hong_Kong", "mwl"),
        PrayerCity("طوكيو", "Tokyo", 35.6762, 139.6503, "Asia/Tokyo", "mwl"),
        PrayerCity("سول", "Seoul", 37.5665, 126.9780, "Asia/Seoul", "mwl"),
        PrayerCity("سيدني", "Sydney", -33.8688, 151.2093, "Australia/Sydney", "mwl"),
        PrayerCity("ملبورن", "Melbourne", -37.8136, 144.9631, "Australia/Melbourne", "mwl"),
        PrayerCity("بيرث", "Perth", -31.9505, 115.8605, "Australia/Perth", "mwl"),
        PrayerCity("أوكلاند", "Auckland", -36.8485, 174.7633, "Pacific/Auckland", "mwl"),
        PrayerCity("لندن", "London", 51.5074, -0.1278, "Europe/London", "mwl"),
        PrayerCity("برمنغهام", "Birmingham", 52.4862, -1.8904, "Europe/London", "mwl"),
        PrayerCity("مانشستر", "Manchester", 53.4808, -2.2426, "Europe/London", "mwl"),
        PrayerCity("دبلن", "Dublin", 53.3498, -6.2603, "Europe/Dublin", "mwl"),
        PrayerCity("باريس", "Paris", 48.8566, 2.3522, "Europe/Paris", "mwl"),
        PrayerCity("مرسيليا", "Marseille", 43.2965, 5.3698, "Europe/Paris", "mwl"),
        PrayerCity("بروكسل", "Brussels", 50.8503, 4.3517, "Europe/Brussels", "mwl"),
        PrayerCity("أمستردام", "Amsterdam", 52.3676, 4.9041, "Europe/Amsterdam", "mwl"),
        PrayerCity("برلين", "Berlin", 52.5200, 13.4050, "Europe/Berlin", "mwl"),
        PrayerCity("ميونخ", "Munich", 48.1351, 11.5820, "Europe/Berlin", "mwl"),
        PrayerCity("فيينا", "Vienna", 48.2082, 16.3738, "Europe/Vienna", "mwl"),
        PrayerCity("زيورخ", "Zurich", 47.3769, 8.5417, "Europe/Zurich", "mwl"),
        PrayerCity("روما", "Rome", 41.9028, 12.4964, "Europe/Rome", "mwl"),
        PrayerCity("مدريد", "Madrid", 40.4168, -3.7038, "Europe/Madrid", "mwl"),
        PrayerCity("برشلونة", "Barcelona", 41.3874, 2.1686, "Europe/Madrid", "mwl"),
        PrayerCity("لشبونة", "Lisbon", 38.7223, -9.1393, "Europe/Lisbon", "mwl"),
        PrayerCity("ستوكهولم", "Stockholm", 59.3293, 18.0686, "Europe/Stockholm", "mwl"),
        PrayerCity("أوسلو", "Oslo", 59.9139, 10.7522, "Europe/Oslo", "mwl"),
        PrayerCity("كوبنهاغن", "Copenhagen", 55.6761, 12.5683, "Europe/Copenhagen", "mwl"),
        PrayerCity("هلسنكي", "Helsinki", 60.1699, 24.9384, "Europe/Helsinki", "mwl"),
        PrayerCity("وارسو", "Warsaw", 52.2297, 21.0122, "Europe/Warsaw", "mwl"),
        PrayerCity("سراييفو", "Sarajevo", 43.8563, 18.4131, "Europe/Sarajevo", "mwl"),
        PrayerCity("تيرانا", "Tirana", 41.3275, 19.8187, "Europe/Tirane", "mwl"),
        PrayerCity("أثينا", "Athens", 37.9838, 23.7275, "Europe/Athens", "mwl"),
        PrayerCity("نيويورك", "New York", 40.7128, -74.0060, "America/New_York", "isna"),
        PrayerCity("واشنطن", "Washington DC", 38.9072, -77.0369, "America/New_York", "isna"),
        PrayerCity("بوسطن", "Boston", 42.3601, -71.0589, "America/New_York", "isna"),
        PrayerCity("أتلانتا", "Atlanta", 33.7490, -84.3880, "America/New_York", "isna"),
        PrayerCity("ميامي", "Miami", 25.7617, -80.1918, "America/New_York", "isna"),
        PrayerCity("شيكاغو", "Chicago", 41.8781, -87.6298, "America/Chicago", "isna"),
        PrayerCity("هيوستن", "Houston", 29.7604, -95.3698, "America/Chicago", "isna"),
        PrayerCity("دالاس", "Dallas", 32.7767, -96.7970, "America/Chicago", "isna"),
        PrayerCity("ديترويت", "Detroit", 42.3314, -83.0458, "America/Detroit", "isna"),
        PrayerCity("دنفر", "Denver", 39.7392, -104.9903, "America/Denver", "isna"),
        PrayerCity("لوس أنجلوس", "Los Angeles", 34.0522, -118.2437, "America/Los_Angeles", "isna"),
        PrayerCity("سان فرانسيسكو", "San Francisco", 37.7749, -122.4194, "America/Los_Angeles", "isna"),
        PrayerCity("سياتل", "Seattle", 47.6062, -122.3321, "America/Los_Angeles", "isna"),
        PrayerCity("تورنتو", "Toronto", 43.6532, -79.3832, "America/Toronto", "isna"),
        PrayerCity("مونتريال", "Montreal", 45.5017, -73.5673, "America/Toronto", "isna"),
        PrayerCity("فانكوفر", "Vancouver", 49.2827, -123.1207, "America/Vancouver", "isna"),
        PrayerCity("مكسيكو سيتي", "Mexico City", 19.4326, -99.1332, "America/Mexico_City", "isna"),
        PrayerCity("ساو باولو", "Sao Paulo", -23.5505, -46.6333, "America/Sao_Paulo", "mwl"),
        PrayerCity("بوينس آيرس", "Buenos Aires", -34.6037, -58.3816, "America/Argentina/Buenos_Aires", "mwl"),
    )

    /** Matches Arabic or English names, ignoring case and small Arabic spelling differences (hamza, ta marbuta, ya). */
    fun search(q: String): List<PrayerCity> {
        val k = norm(q)
        if (k.isEmpty()) return all
        return all.filter { norm(it.ar).contains(k) || it.en.lowercase().contains(k) }
    }

    fun norm(s: String): String = s.trim().lowercase()
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي').replace('ئ', 'ي').replace('ؤ', 'و')
        .replace(Regex("[\\u064B-\\u0652]"), "")

    /**
     * The official UAE timetable is printed for a city, not for every GPS point: the Awqaf / TAMM times for Abu Dhabi are the same
     * for the whole city. Inside the UAE (a listed UAE city within [UAE_RADIUS_KM]) the calculation uses that city's own point, so
     * a phone standing 20 km east of the centre still reads the printed table. Null outside the UAE or far from every listed city.
     */
    fun officialRef(lat: Double, lng: Double): PrayerCity? {
        val c = all.filter { it.method == "uae" && it.tz == "Asia/Dubai" }.minByOrNull { km(it.lat, it.lng, lat, lng) } ?: return null
        return if (km(c.lat, c.lng, lat, lng) <= UAE_RADIUS_KM) c else null
    }

    const val UAE_RADIUS_KM = 45.0

    private fun km(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dl = Math.toRadians(lng1 - lng2) * Math.cos(Math.toRadians((lat1 + lat2) / 2)); val dp = Math.toRadians(lat1 - lat2)
        return Math.sqrt(dl * dl + dp * dp) * 6371.0
    }

    /** The listed city nearest to a point (km-ish, flat approximation is enough to pick a time zone and method). */
    fun nearest(lat: Double, lng: Double): PrayerCity = all.minByOrNull {
        val dl = (it.lng - lng) * Math.cos(Math.toRadians(lat)); val dp = it.lat - lat
        dl * dl + dp * dp
    }!!
}
