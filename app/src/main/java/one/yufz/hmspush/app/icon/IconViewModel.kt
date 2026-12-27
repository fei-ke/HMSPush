package one.yufz.hmspush.app.icon

import com.airbnb.mvrx.MavericksState
import com.airbnb.mvrx.MavericksViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import one.yufz.hmspush.R
import one.yufz.hmspush.app.App
import one.yufz.hmspush.app.HmsPushClient
import one.yufz.hmspush.app.prefs.AppPrefs
import one.yufz.hmspush.common.IconData

data class IconState(
    val icons: List<IconData> = emptyList(),
    val filterKeywords: String = "",
    val importState: IconViewModel.ImportState = IconViewModel.ImportState(false),
    val customIconUrl: String = "",
) : MavericksState {
    val filteredIcons: List<IconData>
        get() = if (filterKeywords.isEmpty()) icons else icons.filter {
            it.appName.contains(filterKeywords, true) || it.packageName.contains(filterKeywords, true)
        }
}

class IconViewModel(initialState: IconState) : MavericksViewModel<IconState>(initialState) {
    data class ImportState(val loading: Boolean, val info: String? = null)

    private val app = App.instance
    private val appPrefs = AppPrefs(app)

    private var importJob: Job? = null

    init {
        loadIcon()
        viewModelScope.launch(Dispatchers.IO) {
            val customIconUrl = appPrefs.customIconUrl
            setState { copy(customIconUrl = customIconUrl) }
        }
    }

    fun fetchIconFromUrl(url: String) {
        importJob?.cancel()
        importJob = viewModelScope.launch {
            appPrefs.customIconUrl = url.trim()
            val effectiveUrl = appPrefs.customIconUrl
            setState { copy(customIconUrl = effectiveUrl, importState = ImportState(true)) }

            try {
                withContext(Dispatchers.IO) {
                    AnipIconRepository.fetch(effectiveUrl).forEach {
                        ensureActive()
                        HmsPushClient.saveIcon(it)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                ensureActive()
                setState { copy(importState = ImportState(false, e.message ?: e.javaClass.simpleName)) }
                return@launch
            }

            setState { copy(importState = ImportState(false, app.getString(R.string.import_complete))) }

            loadIcon()
        }
    }

    fun loadIcon() {
        viewModelScope.launch(Dispatchers.IO) {
            val icons = HmsPushClient.allIcon.mapNotNull { it.toIconData() }
            setState { copy(icons = icons) }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
        setState { copy(importState = ImportState(false)) }
    }

    fun filter(keywords: String) {
        setState { copy(filterKeywords = keywords) }
    }

    fun clearIcons() {
        viewModelScope.launch(Dispatchers.IO) {
            HmsPushClient.deleteIcon()
            loadIcon()
        }
    }

    fun deleteIcon(vararg packageName: String) {
        viewModelScope.launch {
            val set = packageName.toHashSet()
            setState { copy(icons = icons.filterNot { it.packageName in set }) }

            HmsPushClient.deleteIcon(*packageName)
        }
    }
}