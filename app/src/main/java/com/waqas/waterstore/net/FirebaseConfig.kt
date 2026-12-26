package com.waqas.waterstore.net

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/**
 * إعدادات خادم Firebase الخاص بالمياه، مدمجة داخليًا في التطبيق.
 * تُملأ القيمتان من مشروع Firebase الجديد الخاص بالمياه على
 * حساب وقاص قبل البناء النهائي، ولا تظهر للعميل ولا تُعدَّل
 * من الواجهة. الحماية بقواعد أمان قاعدة البيانات.
 */
object FirebaseConfig {
    // مشروع Firebase: Waqas Mineral Water
    const val PROJECT_ID: String = "waqas-mineral-water"
    // مفتاح عميل Firebase من إعدادات المشروع
    const val WEB_API_KEY: String = "AIzaSyD0iRVUkJBRsMePH30ICM0_ojqqsFdNNmM"

    val isEmbedded: Boolean
        get() = PROJECT_ID.isNotBlank() && WEB_API_KEY.isNotBlank()
}
