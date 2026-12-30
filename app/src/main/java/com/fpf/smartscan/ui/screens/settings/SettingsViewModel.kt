package com.fpf.smartscan.ui.screens.settings

import android.app.Application
import android.content.SharedPreferences
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.fpf.smartscan.constants.EncryptedStorageKeys
import com.fpf.smartscan.core.data.BackupManager
import com.fpf.smartscan.core.models.ModelRepository
import com.fpf.smartscan.core.data.EncryptedSharedPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.fpf.smartscan.settings.AppSettings
import com.fpf.smartscan.settings.loadSettings
import com.fpf.smartscan.settings.saveSettings
import com.fpf.smartscan.ui.theme.ColorSchemeType
import com.fpf.smartscan.ui.theme.ThemeManager
import com.fpf.smartscan.ui.theme.ThemeMode
import com.fpf.smartscansdk.ml.models.ModelInfo
import com.fpf.smartscansdk.ml.models.ModelName
import kotlinx.coroutines.flow.update

class SettingsViewModel(
    application: Application,
    private val modelRepository: ModelRepository,
    private val sharedPrefs: SharedPreferences,
    private val encryptedStorage: EncryptedSharedPrefs,
    private val backupManager: BackupManager
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "SettingsViewModel"
    }

    private val _appSettings = MutableStateFlow(AppSettings())
    val appSettings: StateFlow<AppSettings> = _appSettings

    private val _openaiApiKey = MutableStateFlow<String?>(null)
    val openaiApiKey: StateFlow<String?> = _openaiApiKey

    val installedModels = modelRepository.installedModels

    val availableModelRegistry: Map<ModelName, ModelInfo>
        get() = modelRepository.getAvailableModelRegistry()

    val backupEvent = backupManager.backupEvent
    val isBackupLoading = backupManager.isBackupLoading
    val isRestoreLoading = backupManager.isRestoreLoading

    init {
        _appSettings.value = loadSettings(sharedPrefs)
        _openaiApiKey.value = encryptedStorage.getString(EncryptedStorageKeys.OPENAI_API_KEY)
    }

    fun addSearchableImageDirectory(dir: String) {
        val currentSettings = _appSettings.value
        val newDirs = currentSettings.searchableImageDirectories + dir
        _appSettings.value = currentSettings.copy(searchableImageDirectories = newDirs)
        saveSettings(sharedPrefs, _appSettings.value)
    }

    fun deleteSearchableImageDirectory(dir: String) {
        val currentSettings = _appSettings.value
        val newDirs = currentSettings.searchableImageDirectories - dir
        _appSettings.value = currentSettings.copy(searchableImageDirectories = newDirs)
        saveSettings(sharedPrefs, _appSettings.value)
    }
    fun addSearchableVideoDirectory(dir: String) {
        val currentSettings = _appSettings.value
        val newDirs = currentSettings.searchableVideoDirectories + dir
        _appSettings.value = currentSettings.copy(searchableVideoDirectories = newDirs)
        saveSettings(sharedPrefs, _appSettings.value)
    }

    fun deleteSearchableVideoDirectory(dir: String) {
        val currentSettings = _appSettings.value
        val newDirs = currentSettings.searchableVideoDirectories - dir
        _appSettings.value = currentSettings.copy(searchableVideoDirectories = newDirs)
        saveSettings(sharedPrefs, _appSettings.value)
    }

    fun updateTheme(theme: ThemeMode){
        ThemeManager.updateThemeMode(theme)
        val currentSettings = _appSettings.value
        _appSettings.value = currentSettings.copy(theme = theme)
        saveSettings(sharedPrefs, _appSettings.value)
    }

    fun updateColorScheme(colorScheme: ColorSchemeType){
        ThemeManager.updateColorScheme(colorScheme)
        val currentSettings = _appSettings.value
        _appSettings.value = currentSettings.copy(color = colorScheme)
        saveSettings(sharedPrefs, _appSettings.value)
    }

    fun backup(uri: Uri) = backupManager.backup( uri)
    fun restore( uri: Uri) = backupManager.restore(uri)

    fun updateResultsPerRow(n: Int){
        _appSettings.update{currentSettings -> currentSettings.copy(resultsPerRow = n)}
        saveSettings(sharedPrefs, _appSettings.value)
    }

    fun updateOpenaiApiKey(apiKey: String){
        _openaiApiKey.value = apiKey
        if(apiKey.isBlank()){
            encryptedStorage.remove(EncryptedStorageKeys.OPENAI_API_KEY)
        }else{
            encryptedStorage.putString(EncryptedStorageKeys.OPENAI_API_KEY, apiKey)
        }
    }

    fun downloadModel(modelInfo: ModelInfo) = modelRepository.downloadModel(modelInfo)

    fun deleteModel(modelInfo: ModelInfo) = modelRepository.deleteModel(modelInfo)
}
