package com.mobitechtechnologies.scanviora.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")

data class AppSettings(val appLock: Boolean = false, val sort: SortOrder = SortOrder.DATE_DESC, val autoOcr: Boolean = true)

class SettingsStore(private val context: Context) {
    private val APP_LOCK = booleanPreferencesKey("app_lock")
    private val SORT = stringPreferencesKey("sort")
    private val AUTO_OCR = booleanPreferencesKey("auto_ocr")

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            appLock = p[APP_LOCK] ?: false,
            sort = runCatching { SortOrder.valueOf(p[SORT] ?: "") }.getOrDefault(SortOrder.DATE_DESC),
            autoOcr = p[AUTO_OCR] ?: true,
        )
    }

    suspend fun setAppLock(on: Boolean) { context.dataStore.edit { it[APP_LOCK] = on } }
    suspend fun setSort(s: SortOrder) { context.dataStore.edit { it[SORT] = s.name } }
    suspend fun setAutoOcr(on: Boolean) { context.dataStore.edit { it[AUTO_OCR] = on } }
}
