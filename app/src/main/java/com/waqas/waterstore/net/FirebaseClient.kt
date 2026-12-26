package com.waqas.waterstore.net

import android.content.Context
import android.content.SharedPreferences
import com.waqas.waterstore.data.WaterOrder
import com.waqas.waterstore.data.WaterRemittance
import com.waqas.waterstore.data.WaterProduct
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/** خطأ اتصال برسالة عربية بسيطة جاهزة للعرض. */
class FirebaseException(message: String) : Exception(message)

/**
 * عميل الخادم المشترك المدمج داخليًا (Firebase Auth + Firestore)
 * عبر واجهات REST الرسمية ودون أي SDK خارجي. إعدادات الخادم
 * ثوابت داخلية لا تظهر للمستخدم ولا تُعدَّل من الواجهة،
 * والحماية بقواعد أمان قاعدة البيانات.
 *
 * مجموعات المياه منفصلة تمامًا: water_products وwater_orders
 * وwater_meta وwater_customers.
 *
 * كل الدوال حاجبة ويجب استدعاؤها من خيط خلفي.
 */
class FirebaseClient(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("water_session", Context.MODE_PRIVATE)

    var uid: String
        get() = prefs.getString("uid", "") ?: ""
        private set(value) = prefs.edit().putString("uid", value).apply()

    var email: String
        get() = prefs.getString("email", "") ?: ""
        private set(value) = prefs.edit().putString("email", value).apply()

    val isSignedIn: Boolean get() = uid.isNotBlank()

    private var idToken: String
        get() = prefs.getString("idToken", "") ?: ""
        set(value) = prefs.edit().putString("idToken", value).apply()

    private var refreshToken: String
        get() = prefs.getString("refreshToken", "") ?: ""
        set(value) = prefs.edit().putString("refreshToken", value).apply()

    private var tokenExpiresAt: Long
        get() = prefs.getLong("tokenExpiresAt", 0L)
        set(value) = prefs.edit().putLong("tokenExpiresAt", value).apply()

    // ---------- المصادقة ----------

    fun signUp(email: String, password: String) = authRequest("signUp", email, password)

    fun signIn(email: String, password: String) =
        authRequest("signInWithPassword", email, password)

    fun signOut() {
        prefs.edit().clear().apply()
    }

    private fun authRequest(action: String, email: String, password: String) {
        val url = "https://identitytoolkit.googleapis.com/v1/accounts:$action" +
            "?key=${enc(FirebaseConfig.WEB_API_KEY)}"
        val body = JSONObject()
            .put("email", email.trim())
            .put("password", password)
            .put("returnSecureToken", true)
        val response = postJson(url, body, null)
        this.email = email.trim()
        uid = response.optString("localId")
        idToken = response.optString("idToken")
        refreshToken = response.optString("refreshToken")
        val expiresIn = response.optString("expiresIn").toLongOrNull() ?: 3600L
        tokenExpiresAt = System.currentTimeMillis() + expiresIn * 1000L
        if (uid.isBlank() || idToken.isBlank()) {
            throw FirebaseException("تعذر إتمام تسجيل الدخول، حاول مرة أخرى.")
        }
    }

    private fun ensureFreshToken() {
        if (uid.isBlank() || refreshToken.isBlank()) {
            throw FirebaseException("سجّل الدخول أولًا من شاشة حسابي.")
        }
        if (System.currentTimeMillis() < tokenExpiresAt - 60_000L) return
        val url = "https://securetoken.googleapis.com/v1/token" +
            "?key=${enc(FirebaseConfig.WEB_API_KEY)}"
        val body = JSONObject()
            .put("grant_type", "refresh_token")
            .put("refresh_token", refreshToken)
        val response = postJson(url, body, null)
        idToken = response.optString("id_token")
        refreshToken = response.optString("refresh_token", refreshToken)
        val expiresIn = response.optString("expires_in").toLongOrNull() ?: 3600L
        tokenExpiresAt = System.currentTimeMillis() + expiresIn * 1000L
        if (idToken.isBlank()) throw FirebaseException("انتهت الجلسة، سجّل الدخول من جديد.")
    }

    // ---------- بيانات المتجر والتحكم ----------

    /** معرّف حساب التحكم إن فُعّل المتجر، وإلا نص فارغ. */
    fun fetchAdminUid(): String {
        val doc = getDocumentOrNull("water_meta", "store") ?: return ""
        return doc.optString("adminUid")
    }

    /** يفعّل الحساب الحالي حسابَ تحكم (أول مرة فقط) ويزرع الأصناف. */
    fun claimAdminAndSeed(seed: List<WaterProduct>) {
        ensureFreshToken()
        val now = System.currentTimeMillis()
        createDocument(
            "water_meta", "store",
            mapOf(
                "adminUid" to uid,
                "storeName" to "وقاص – مياه معدنية طبيعية",
                "createdAt" to now
            )
        )
        if (fetchProducts().isEmpty()) {
            seed.forEach { createDocument("water_products", it.id, productFields(it)) }
        }
    }

    fun fetchProducts(): List<WaterProduct> {
        if (isSignedIn) ensureFreshToken()
        return listCollection("water_products")
            .map { (id, f) -> productFromFields(id, f) }
            .filter { it.name.isNotBlank() }
            .sortedWith(compareBy<WaterProduct> { it.sortOrder }.thenBy { it.name })
    }

    fun createProduct(product: WaterProduct): String {
        ensureFreshToken()
        return createDocument("water_products", null, productFields(product))
    }

    fun updateProduct(product: WaterProduct) {
        ensureFreshToken()
        patchDocument("water_products", product.id, productFields(product))
    }

    fun deleteProduct(productId: String) {
        ensureFreshToken()
        requestRaw("DELETE", "${documentsBase()}/water_products/${enc(productId)}", "", idToken)
    }

    // ---------- الطلبات ----------

    fun createOrder(order: WaterOrder): String {
        ensureFreshToken()
        return createDocument(
            "water_orders", null,
            mapOf(
                "ownerId" to uid,
                "customerName" to order.customerName,
                "customerPhone" to order.customerPhone,
                "customerAddress" to order.customerAddress,
                "notes" to order.notes,
                "itemsText" to order.itemsText,
                "total" to order.total,
                "status" to WaterOrder.STATUS_NEW,
                "createdAt" to order.createdAt,
                "updatedAt" to order.updatedAt,
                "customerLat" to order.customerLat,
                "customerLng" to order.customerLng,
                "deliveryUid" to "",
                "deliveryName" to "",
                "deliveryPhone" to "",
                "deliveryLat" to 0.0,
                "deliveryLng" to 0.0,
                "deliveryLocationAt" to 0L,
                "confirmationCode" to order.confirmationCode,
                "collectedAmount" to 0.0,
                "paymentMethod" to order.paymentMethod,
                "eventsText" to order.eventsText
            )
        )
    }

    /** طلبات العميل الحالي وحده، الأحدث أولًا. */
    fun fetchMyOrders(): List<WaterOrder> {
        ensureFreshToken()
        return queryByField("water_orders", "ownerId", uid)
            .map { (id, f) -> orderFromFields(id, f) }
            .sortedByDescending { it.createdAt }
    }

    /** كل الطلبات لحساب التحكم وحده، الأحدث أولًا. */
    fun fetchAllOrders(): List<WaterOrder> {
        ensureFreshToken()
        return listCollection("water_orders")
            .map { (id, f) -> orderFromFields(id, f) }
            .sortedByDescending { it.createdAt }
    }

    fun updateOrderStatus(orderId: String, status: String) {
        ensureFreshToken()
        patchDocument(
            "water_orders", orderId,
            mapOf("status" to status, "updatedAt" to System.currentTimeMillis())
        )
    }

    /** يحفظ بيانات العميل الأساسية في مستنده وحده. */
    fun saveCustomerProfile(name: String, phone: String) {
        ensureFreshToken()
        val now = System.currentTimeMillis()
        val existing = getDocumentOrNull("water_customers", uid)
        val fields = mapOf<String, Any>(
            "name" to name, "phone" to phone, "email" to email,
            "createdAt" to (existing?.optLong("createdAt", now) ?: now),
            "updatedAt" to now
        )
        if (existing == null) createDocument("water_customers", uid, fields)
        else patchDocument("water_customers", uid, fields)
    }


    // ---------- التوصيل والتتبع الحي ----------

    /** طلب واحد بمعرّفه، لشاشة التتبع الحي. */
    fun fetchOrder(orderId: String): WaterOrder? {
        ensureFreshToken()
        val f = getDocumentOrNull("water_orders", orderId) ?: return null
        return orderFromFields(orderId, f)
    }

    /** تحديث حقول محددة في طلب (إسناد/حالة/موقع/تحصيل/أحداث). */
    fun patchOrder(orderId: String, fields: Map<String, Any>) {
        ensureFreshToken()
        val all = fields.toMutableMap()
        all["updatedAt"] = System.currentTimeMillis()
        patchDocument("water_orders", orderId, all)
    }

    /** الطلبات الجاهزة للتوصيل وغير المسندة بعد. */
    fun fetchReadyOrders(): List<WaterOrder> {
        ensureFreshToken()
        return queryByField("water_orders", "status", WaterOrder.STATUS_READY)
            .map { (id, f) -> orderFromFields(id, f) }
            .filter { it.deliveryUid.isBlank() }
            .sortedBy { it.createdAt }
    }

    /** طلبات موظف توصيل بعينه، الأحدث أولًا. */
    fun fetchDriverOrders(driverUid: String): List<WaterOrder> {
        ensureFreshToken()
        return queryByField("water_orders", "deliveryUid", driverUid)
            .map { (id, f) -> orderFromFields(id, f) }
            .sortedByDescending { it.createdAt }
    }

    /** ملف موظف التوصيل الحالي إن سجّل من تطبيق التوصيل. */
    fun fetchMyDriverProfile(): com.waqas.waterstore.data.WaterDriver? {
        ensureFreshToken()
        val f = getDocumentOrNull("water_drivers", uid) ?: return null
        return driverFromFields(uid, f)
    }

    /** يسجل/يحدّث ملف موظف التوصيل دون المساس باعتماده. */
    fun saveDriverProfile(name: String, phone: String) {
        ensureFreshToken()
        val now = System.currentTimeMillis()
        val existing = getDocumentOrNull("water_drivers", uid)
        if (existing == null) {
            createDocument(
                "water_drivers", uid,
                mapOf(
                    "name" to name, "phone" to phone, "email" to email,
                    "approved" to false, "available" to true,
                    "lat" to 0.0, "lng" to 0.0, "locationAt" to 0L,
                    "createdAt" to now, "updatedAt" to now
                )
            )
        } else {
            patchDocument(
                "water_drivers", uid,
                mapOf(
                    "name" to name, "phone" to phone,
                    "email" to email, "updatedAt" to now
                )
            )
        }
    }

    /** كل موظفي التوصيل لحساب التحكم. */
    fun fetchDrivers(): List<com.waqas.waterstore.data.WaterDriver> {
        ensureFreshToken()
        return listCollection("water_drivers")
            .map { (id, f) -> driverFromFields(id, f) }
            .sortedBy { it.name }
    }

    /** اعتماد موظف توصيل أو إيقافه من التحكم. */
    fun setDriverApproved(driverUid: String, approved: Boolean) {
        ensureFreshToken()
        patchDocument(
            "water_drivers", driverUid,
            mapOf("approved" to approved, "updatedAt" to System.currentTimeMillis())
        )
    }

    /** إحداثيات موظف التوصيل الحية في ملفه. */
    fun updateDriverLocation(lat: Double, lng: Double) {
        ensureFreshToken()
        val now = System.currentTimeMillis()
        patchDocument(
            "water_drivers", uid,
            mapOf("lat" to lat, "lng" to lng, "locationAt" to now, "updatedAt" to now)
        )
    }

    /** موقع المتجر/المخزن المحفوظ في مستند التفعيل، إن ضُبط. */
    fun fetchStoreLocation(): Pair<Double, Double>? {
        val doc = getDocumentOrNull("water_meta", "store") ?: return null
        val lat = doc.optDouble("storeLat", 0.0)
        val lng = doc.optDouble("storeLng", 0.0)
        return if (lat != 0.0 || lng != 0.0) lat to lng else null
    }

    /** ضبط موقع المتجر/المخزن من التحكم لملاحة موظف التوصيل. */
    fun saveStoreLocation(lat: Double, lng: Double) {
        ensureFreshToken()
        patchDocument(
            "water_meta", "store",
            mapOf("storeLat" to lat, "storeLng" to lng)
        )
    }

    /** صورة إثبات استلام/تسليم (Base64 مضغوطة) في مستند مستقل. */
    fun saveProofPhoto(orderId: String, field: String, base64: String) {
        ensureFreshToken()
        val now = System.currentTimeMillis()
        val existing = getDocumentOrNull("water_order_proofs", orderId)
        if (existing == null) {
            createDocument(
                "water_order_proofs", orderId,
                mapOf(field to base64, "updatedAt" to now)
            )
        } else {
            patchDocument(
                "water_order_proofs", orderId,
                mapOf(field to base64, "updatedAt" to now)
            )
        }
    }


    // ---------- توريدات المناديب ----------

    /** كل التوريدات لحساب التحكم، الأحدث أولًا. */
    fun fetchRemittances(): List<WaterRemittance> {
        ensureFreshToken()
        return listCollection("water_remittances")
            .map { (id, f) -> remittanceFromFields(id, f) }
            .sortedByDescending { it.createdAt }
    }

    /** توريدات موظف التوصيل الحالي وحده، الأحدث أولًا. */
    fun fetchMyRemittances(): List<WaterRemittance> {
        ensureFreshToken()
        return queryByField("water_remittances", "driverUid", uid)
            .map { (id, f) -> remittanceFromFields(id, f) }
            .sortedByDescending { it.createdAt }
    }

    /** تسجيل توريد مبلغ من مندوب إلى الإدارة (التحكم وحده). */
    fun createRemittance(
        driverUid: String, driverName: String,
        amount: Double, note: String
    ): String {
        ensureFreshToken()
        val now = System.currentTimeMillis()
        return createDocument(
            "water_remittances", null,
            mapOf(
                "driverUid" to driverUid, "driverName" to driverName,
                "amount" to amount, "note" to note,
                "createdAt" to now, "createdBy" to uid
            )
        )
    }

    private fun remittanceFromFields(id: String, f: JSONObject) =
        WaterRemittance(
            id = id,
            driverUid = f.optString("driverUid"),
            driverName = f.optString("driverName"),
            amount = f.optDouble("amount", 0.0),
            note = f.optString("note"),
            createdAt = f.optLong("createdAt", 0L),
            createdBy = f.optString("createdBy")
        )

    private fun driverFromFields(
        id: String, f: JSONObject
    ) = com.waqas.waterstore.data.WaterDriver(
        uid = id,
        name = f.optString("name"),
        phone = f.optString("phone"),
        email = f.optString("email"),
        approved = f.optBoolean("approved", false),
        available = f.optBoolean("available", true),
        lat = f.optDouble("lat", 0.0),
        lng = f.optDouble("lng", 0.0),
        locationAt = f.optLong("locationAt", 0L),
        createdAt = f.optLong("createdAt", 0L),
        updatedAt = f.optLong("updatedAt", 0L)
    )

    // ---------- تحويل الحقول ----------

    private fun productFields(p: WaterProduct): Map<String, Any> = mapOf(
        "name" to p.name, "size" to p.size, "description" to p.description,
        "price" to p.price, "available" to p.available,
        "imageUrl" to p.imageUrl, "icon" to p.icon,
        "sortOrder" to p.sortOrder,
        "createdAt" to p.createdAt, "updatedAt" to p.updatedAt
    )

    private fun productFromFields(id: String, f: JSONObject) = WaterProduct(
        id = id,
        name = f.optString("name"),
        size = f.optString("size"),
        description = f.optString("description"),
        price = f.optDouble("price", 0.0),
        available = f.optBoolean("available", true),
        imageUrl = f.optString("imageUrl"),
        icon = f.optString("icon", "💧").ifBlank { "💧" },
        sortOrder = f.optInt("sortOrder", 0),
        createdAt = f.optLong("createdAt", 0L),
        updatedAt = f.optLong("updatedAt", 0L)
    )

    private fun orderFromFields(id: String, f: JSONObject) = WaterOrder(
        id = id,
        ownerId = f.optString("ownerId"),
        customerName = f.optString("customerName"),
        customerPhone = f.optString("customerPhone"),
        customerAddress = f.optString("customerAddress"),
        notes = f.optString("notes"),
        itemsText = f.optString("itemsText"),
        total = f.optDouble("total", 0.0),
        status = f.optString("status", WaterOrder.STATUS_NEW),
        createdAt = f.optLong("createdAt", 0L),
        updatedAt = f.optLong("updatedAt", 0L),
        customerLat = f.optDouble("customerLat", 0.0),
        customerLng = f.optDouble("customerLng", 0.0),
        deliveryUid = f.optString("deliveryUid"),
        deliveryName = f.optString("deliveryName"),
        deliveryPhone = f.optString("deliveryPhone"),
        deliveryLat = f.optDouble("deliveryLat", 0.0),
        deliveryLng = f.optDouble("deliveryLng", 0.0),
        deliveryLocationAt = f.optLong("deliveryLocationAt", 0L),
        confirmationCode = f.optString("confirmationCode"),
        collectedAmount = f.optDouble("collectedAmount", 0.0),
        paymentMethod = f.optString("paymentMethod", "cash_on_delivery"),
        eventsText = f.optString("eventsText")
    )

    // ---------- Firestore REST ----------

    private fun documentsBase(): String =
        "https://firestore.googleapis.com/v1/projects/${FirebaseConfig.PROJECT_ID}" +
            "/databases/(default)/documents"

    private fun encodeFields(fields: Map<String, Any>): JSONObject {
        val out = JSONObject()
        for ((key, value) in fields) {
            val v = JSONObject()
            when (value) {
                is String -> v.put("stringValue", value)
                is Boolean -> v.put("booleanValue", value)
                is Int -> v.put("integerValue", value.toString())
                is Long -> v.put("integerValue", value.toString())
                is Double -> v.put("doubleValue", value)
                else -> v.put("stringValue", value.toString())
            }
            out.put(key, v)
        }
        return out
    }

    private fun decodeFields(fields: JSONObject): JSONObject {
        val out = JSONObject()
        val keys = fields.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val v = fields.optJSONObject(key) ?: continue
            when {
                v.has("stringValue") -> out.put(key, v.optString("stringValue"))
                v.has("booleanValue") -> out.put(key, v.optBoolean("booleanValue"))
                v.has("integerValue") ->
                    out.put(key, v.optString("integerValue").toLongOrNull() ?: 0L)
                v.has("doubleValue") -> out.put(key, v.optDouble("doubleValue"))
                v.has("timestampValue") -> out.put(key, v.optString("timestampValue"))
                else -> out.put(key, "")
            }
        }
        return out
    }

    private fun docIdFromName(name: String): String = name.substringAfterLast('/')

    private fun createDocument(
        collection: String, documentId: String?, fields: Map<String, Any>
    ): String {
        var url = "${documentsBase()}/$collection"
        if (!documentId.isNullOrBlank()) url += "?documentId=${enc(documentId)}"
        val body = JSONObject().put("fields", encodeFields(fields))
        val response = postJson(url, body, idToken)
        return docIdFromName(response.optString("name"))
    }

    private fun patchDocument(collection: String, id: String, fields: Map<String, Any>) {
        val mask = fields.keys.joinToString("&") { "updateMask.fieldPaths=${enc(it)}" }
        val url = "${documentsBase()}/$collection/${enc(id)}?$mask"
        val body = JSONObject().put("fields", encodeFields(fields))
        val raw = requestRaw("PATCH", url, body.toString(), idToken)
        if (raw.isBlank()) throw FirebaseException("تعذر إتمام العملية، حاول لاحقًا.")
        JSONObject(raw)
    }

    private fun getDocumentOrNull(collection: String, id: String): JSONObject? {
        val url = "${documentsBase()}/$collection/${enc(id)}"
        val token = if (isSignedIn) { ensureFreshToken(); idToken } else null
        return try {
            val raw = requestRaw("GET", url, "", token)
            val doc = JSONObject(raw)
            decodeFields(doc.optJSONObject("fields") ?: JSONObject())
        } catch (e: FirebaseException) {
            if (e.message?.contains("غير موجود") == true) null else throw e
        }
    }

    private fun listCollection(collection: String): List<Pair<String, JSONObject>> {
        val url = "${documentsBase()}/$collection?pageSize=300"
        val raw = requestRaw("GET", url, "", if (isSignedIn) idToken else null)
        val docs = JSONObject(raw).optJSONArray("documents") ?: JSONArray()
        return (0 until docs.length()).map { i ->
            val doc = docs.getJSONObject(i)
            docIdFromName(doc.optString("name")) to
                decodeFields(doc.optJSONObject("fields") ?: JSONObject())
        }
    }

    private fun queryByField(
        collection: String, field: String, value: String
    ): List<Pair<String, JSONObject>> {
        val structured = JSONObject()
            .put("from", JSONArray().put(JSONObject().put("collectionId", collection)))
            .put(
                "where", JSONObject().put(
                    "fieldFilter", JSONObject()
                        .put("field", JSONObject().put("fieldPath", field))
                        .put("op", "EQUAL")
                        .put("value", JSONObject().put("stringValue", value))
                )
            )
            .put("limit", 300)
        val body = JSONObject().put("structuredQuery", structured)
        val raw = requestRaw("POST", "${documentsBase()}:runQuery", body.toString(), idToken)
        val rows = JSONArray(raw)
        val result = mutableListOf<Pair<String, JSONObject>>()
        for (i in 0 until rows.length()) {
            val doc = rows.getJSONObject(i).optJSONObject("document") ?: continue
            result.add(
                docIdFromName(doc.optString("name")) to
                    decodeFields(doc.optJSONObject("fields") ?: JSONObject())
            )
        }
        return result
    }

    // ---------- HTTP ----------

    private fun enc(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun postJson(url: String, body: JSONObject, token: String?): JSONObject {
        val raw = requestRaw("POST", url, body.toString(), token)
        return try {
            JSONObject(raw)
        } catch (e: Exception) {
            throw FirebaseException("تعذر إتمام العملية، حاول لاحقًا.")
        }
    }

    private fun requestRaw(
        method: String, url: String, body: String, token: String?
    ): String {
        if (!FirebaseConfig.isEmbedded) {
            throw FirebaseException("الخادم يُجهَّز الآن، حاول بعد قليل.")
        }
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 20_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (!token.isNullOrBlank()) {
                connection.setRequestProperty("Authorization", "Bearer $token")
            }
            if (body.isNotEmpty()) {
                connection.doOutput = true
                OutputStreamWriter(connection.outputStream, StandardCharsets.UTF_8).use {
                    it.write(body)
                }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream
            else connection.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8))
                    .use { reader -> reader.readText() }
            } ?: ""
            if (code !in 200..299) throw FirebaseException(friendlyError(code, text))
            return text
        } catch (e: FirebaseException) {
            throw e
        } catch (e: Exception) {
            throw FirebaseException("تعذر الاتصال بالخادم، تحقق من الإنترنت وحاول مرة أخرى.")
        } finally {
            connection.disconnect()
        }
    }

    private fun friendlyError(code: Int, body: String): String {
        val message = try {
            JSONObject(body).optJSONObject("error")?.optString("message") ?: ""
        } catch (e: Exception) {
            ""
        }
        return when {
            message.contains("EMAIL_EXISTS") -> "هذا البريد مسجل من قبل، سجّل الدخول."
            message.contains("INVALID_LOGIN_CREDENTIALS") ||
                message.contains("INVALID_PASSWORD") ||
                message.contains("EMAIL_NOT_FOUND") ->
                "البريد أو كلمة المرور غير صحيحة."
            message.contains("WEAK_PASSWORD") ->
                "كلمة المرور قصيرة، اجعلها 6 أحرف على الأقل."
            message.contains("INVALID_EMAIL") -> "صيغة البريد الإلكتروني غير صحيحة."
            code == 404 -> "المطلوب غير موجود."
            code == 403 -> "لا تملك صلاحية تنفيذ هذه العملية بهذا الحساب."
            code == 409 -> "هذا العنصر موجود من قبل."
            else -> "تعذر إتمام العملية، حاول لاحقًا."
        }
    }
}
