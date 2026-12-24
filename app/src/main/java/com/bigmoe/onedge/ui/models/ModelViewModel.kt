package com.bigmoe.onedge.ui.models

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bigmoe.onedge.core.EngineController
import com.bigmoe.onedge.core.EngineState
import com.bigmoe.onedge.core.LoadAdvice
import com.bigmoe.onedge.core.ModelFile
import com.bigmoe.onedge.core.ModelManager
import com.bigmoe.onedge.data.local.datastore.EngineSettings
import com.bigmoe.onedge.data.local.AutoSaveStore
import com.bigmoe.onedge.data.local.ModelRunConfigCodec
import com.bigmoe.onedge.data.local.ModelRunRepository
import com.bigmoe.onedge.data.local.entity.ModelRunEntity
import com.bigmoe.onedge.data.local.datastore.EngineSettingsDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.File
import com.bigmoe.onedge.i18n.tr

data class ImportProgress(val name: String, val copiedBytes: Long, val totalBytes: Long)

/** A load the person still has to confirm (shows [advice] first). */
data class PendingLoad(
    val path: String,
    val advice: LoadAdvice,
    val projectors: List<ModelFile> = emptyList(),
    val selectedProjector: String? = null
)

data class ModelsUiState(
    val models: List<ModelFile> = emptyList(),
    val drafts: List<ModelFile> = emptyList(),
    val incompleteImports: List<com.bigmoe.onedge.core.IncompleteModelImport> = emptyList(),
    val modelDrafts: Map<String, String> = emptyMap(),
    val existingPathInput: String = "",
    val importProgress: ImportProgress? = null,
    val pendingLoad: PendingLoad? = null,
    val message: String? = null,
    val modelsDir: String = "",
    val modelRuns: List<ModelRunEntity> = emptyList(),
    val loadingRunId: String? = null
)

class ModelViewModel(
    private val modelManager: ModelManager,
    private val engineController: EngineController,
    private val settingsDataStore: EngineSettingsDataStore,
    private val autoSaveStore: AutoSaveStore,
    private val modelRunRepository: ModelRunRepository,
    private val totalRamBytes: () -> Long
) : ViewModel() {

    private val _uiState = MutableStateFlow(ModelsUiState(modelsDir = modelManager.directoryPath()))
    val uiState: StateFlow<ModelsUiState> = _uiState.asStateFlow()

    val engineState: StateFlow<EngineState> = engineController.state

    val settings: StateFlow<EngineSettings> = settingsDataStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), EngineSettings())

    private var importJob: Job? = null
    private var historyLoadJob: Job? = null

    init {
        viewModelScope.launch {
            modelRunRepository.observeRecent().collect { runs ->
                _uiState.update { it.copy(modelRuns = runs) }
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            // Reading incomplete groups first also performs recovery of an interrupted shard promotion.
            val incomplete = modelManager.listIncompleteImports()
            val list = modelManager.listModels()
            val drafts = modelManager.listDrafts()
            val links = list.mapNotNull { model -> modelManager.draftForModel(model.path)?.let { model.path to it } }.toMap()
            _uiState.update { it.copy(models = list, drafts = drafts, incompleteImports = incomplete, modelDrafts = links) }
        }
    }

    fun importModel(resolver: ContentResolver, uri: Uri) = importModels(resolver, listOf(uri))

    fun importModels(resolver: ContentResolver, uris: List<Uri>, targetImportId: String? = null) {
        if (importJob?.isActive == true || uris.isEmpty()) return
        importJob = viewModelScope.launch {
            _uiState.update { it.copy(message = null, importProgress = ImportProgress("…", 0, 0)) }
            try {
                val result = modelManager.importModelsIncrementally(resolver, uris, targetImportId) { copied, total ->
                    _uiState.update { s -> s.copy(importProgress = ImportProgress(s.importProgress?.name ?: "…", copied, total)) }
                }
                _uiState.update { it.copy(message = result.message) }
                refresh()
            } catch (e: CancellationException) {
                _uiState.update { it.copy(message = tr("Import cancelled")) }
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(message = e.message ?: tr("Import failed")) }
                refresh()
            } finally {
                _uiState.update { it.copy(importProgress = null) }
            }
        }
    }

    fun removeIncompleteImport(id: String) {
        viewModelScope.launch {
            val removed = modelManager.removeIncompleteImport(id)
            _uiState.update { it.copy(message = if (removed) tr("Removed the incomplete import and its app-owned partial copies.") else tr("Could not remove this incomplete import.")) }
            refresh()
        }
    }

    fun setExistingPathInput(value: String) { _uiState.update { it.copy(existingPathInput = value) } }

    fun showMessage(message: String) { _uiState.update { it.copy(message = message) } }

    fun registerExistingPath() {
        val path = _uiState.value.existingPathInput.trim()
        if (path.isEmpty()) {
            _uiState.update { it.copy(message = tr("Enter an absolute file path first.")) }
            return
        }
        viewModelScope.launch {
            try {
                val file = modelManager.registerExistingPath(path)
                _uiState.update { it.copy(message = tr("Registered without copying: {0}", file.name), existingPathInput = "") }
                refresh()
            } catch (e: Exception) {
                _uiState.update { it.copy(message = e.message ?: tr("Could not register the path")) }
            }
        }
    }

    fun attachDraft(modelPath: String, draftPath: String?) {
        viewModelScope.launch {
            try {
                modelManager.attachDraft(modelPath, draftPath)
                _uiState.update { it.copy(message = if (draftPath == null) tr("Detached the MTP draft.") else tr("Attached {0} as the separate MTP draft.", File(draftPath).name)) }
                refresh()
            } catch (e: Exception) {
                _uiState.update { it.copy(message = e.message ?: tr("Could not attach the draft")) }
            }
        }
    }

    /** Copy a separately selected MTP GGUF into private storage, validate it, then attach it to the chosen target model. */
    fun importAndAttachDraft(resolver: ContentResolver, uri: Uri, modelPath: String) {
        if (importJob?.isActive == true) {
            _uiState.update { it.copy(message = tr("Wait for the current import to finish before attaching an MTP draft.")) }
            return
        }
        importJob = viewModelScope.launch {
            _uiState.update { it.copy(message = null, importProgress = ImportProgress(tr("MTP draft"), 0, 0)) }
            try {
                val draft = modelManager.importAndAttachDraft(resolver, uri, modelPath) { copied, total ->
                    _uiState.update { it.copy(importProgress = ImportProgress(tr("MTP draft"), copied, total)) }
                }
                _uiState.update { it.copy(message = tr("Imported and attached {0} as the separate MTP draft.", draft.name)) }
                refresh()
            } catch (e: CancellationException) {
                _uiState.update { it.copy(message = tr("MTP draft import cancelled.")) }
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(message = e.message ?: tr("Could not import the MTP draft.")) }
                refresh()
            } finally {
                _uiState.update { it.copy(importProgress = null) }
            }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
    }

    /** Step 1: run the pre-flight checks and ask for confirmation. */
    fun requestLoad(path: String) {
        if (ModelManager.isProjectorName(path)) {
            _uiState.update { it.copy(message = tr("A vision projector is loaded together with its text model; choose the text model to load it.")) }
            return
        }
        viewModelScope.launch {
            val s = settingsDataStore.settingsFlow.first()
            // Split validation inspects only GGUF headers/tensor descriptors, but that still involves
            // file I/O; do not freeze Compose while checking a multi-shard model.
            val advice = withContext(Dispatchers.IO) {
                ModelManager.adviseLoad(File(path), totalRamBytes(), s.toLoadConfig())
            }
            val projectors = _uiState.value.models.filter { ModelManager.isProjectorName(it.name) }
            // By name, or the projector this very model was loaded with last time. Never a projector that was
            // used with a different model: a mismatched mmproj makes the whole load fail.
            val selected = ModelManager.suggestProjector(ModelFile(path, File(path).name, File(path).length()), projectors)?.path
                ?: s.lastMmprojPath.takeIf { candidate -> s.lastModelPath == path && projectors.any { it.path == candidate } }
            _uiState.update { it.copy(pendingLoad = PendingLoad(path, advice, projectors, selected), message = null) }
        }
    }

    fun dismissPendingLoad() {
        _uiState.update { it.copy(pendingLoad = null) }
    }

    fun selectProjector(path: String?) {
        _uiState.update { state -> state.copy(pendingLoad = state.pendingLoad?.copy(selectedProjector = path)) }
    }

    /** Step 2: load. The engine state (Loading / Ready / Failed) is observed through [engineState]. */
    fun confirmLoad() {
        val pending = _uiState.value.pendingLoad ?: return
        if (!pending.advice.canLoad) {
            dismissPendingLoad()
            return
        }
        _uiState.update { it.copy(pendingLoad = null) }
        loadNow(pending.path, pending.selectedProjector)
    }

    /** Reload the current model with the current settings (used after load-time settings changed). */
    fun reloadCurrent() {
        val ready = engineState.value as? EngineState.Ready ?: return
        loadNow(ready.info.path, ready.info.mmprojPath, ready.info.draftModelPath)
    }

    private fun loadNow(path: String, mmprojPath: String?, currentDraftPath: String? = null) {
        viewModelScope.launch {
            val base = settingsDataStore.settingsFlow.first()
            val s = autoSaveStore.settingsForModelPath(path, base)
            val draftPath = if (s.spec.usesDraftFile(s.separateMtpDraftEnabled))
                currentDraftPath?.takeIf { File(it).isFile } ?: modelManager.draftForModel(path) else null
            val result = loadAndRecord(path, s.toLoadConfig(), mmprojPath, draftPath)
            _uiState.update { it.copy(message = result) }
        }
    }

    /**
     * Replays a saved load-time configuration without changing the person's global Settings.
     * The new attempt is itself recorded, including a failed or interrupted load.
     */
    fun loadRunAgain(id: String) {
        if (historyLoadJob?.isActive == true) return
        historyLoadJob = viewModelScope.launch {
            _uiState.update { it.copy(loadingRunId = id) }
            try {
            val saved = modelRunRepository.getById(id)
            if (saved == null) {
                _uiState.update { it.copy(message = tr("This saved model run is no longer available.")) }
                return@launch
            }
            if (!modelRunRepository.canLoad(saved)) {
                _uiState.update {
                    it.copy(message = tr("Cannot load this saved run: the model or required draft file is missing, or its settings are invalid."))
                }
                return@launch
            }
            val config = ModelRunConfigCodec.decode(saved.loadConfigJson)
            if (config == null) {
                _uiState.update { it.copy(message = tr("The saved model settings are not readable.")) }
                return@launch
            }
            // Recheck current storage/RAM constraints before replaying an old configuration.
            val advice = withContext(Dispatchers.IO) {
                ModelManager.adviseLoad(File(saved.modelPath), totalRamBytes(), config)
            }
            if (!advice.canLoad) {
                _uiState.update { it.copy(message = advice.errors.joinToString("\n")) }
                return@launch
            }
            val missingProjector = saved.mmprojPath?.takeIf { !File(it).isFile }
            val projector = saved.mmprojPath?.takeIf { File(it).isFile }
            val warnings = buildList {
                missingProjector?.let {
                    add(tr("The saved vision projector {0} is missing; this run will load as text-only.", File(it).name))
                }
                addAll(advice.warnings)
            }
            val warning = warnings.takeIf { it.isNotEmpty() }?.joinToString("\n")
            val result = loadAndRecord(
                path = saved.modelPath,
                config = config,
                mmprojPath = projector,
                draftPath = saved.draftPath?.takeIf { File(it).isFile },
                initialWarning = warning
            )
            _uiState.update { it.copy(message = result) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(message = e.message ?: tr("Could not replay this model run.")) }
            } finally {
                _uiState.update { it.copy(loadingRunId = null) }
            }
        }
    }

    fun deleteModelRun(id: String) {
        viewModelScope.launch { modelRunRepository.delete(id) }
    }

    fun canLoadRun(run: ModelRunEntity): Boolean = modelRunRepository.canLoad(run)

    private suspend fun loadAndRecord(
        path: String,
        config: com.bigmoe.onedge.core.LoadConfig,
        mmprojPath: String?,
        draftPath: String?,
        initialWarning: String? = null
    ): String? {
        val runId = modelRunRepository.beginLoad(
            modelPath = path,
            modelName = File(path).name,
            mmprojPath = mmprojPath,
            draftPath = draftPath,
            config = config
        )
        var activeProjector = mmprojPath
        var warning = initialWarning
        var error = engineController.loadModel(path, config, activeProjector, draftPath)

        // A mismatched or damaged projector should not make an otherwise valid text model unusable.
        val attemptedProjector = activeProjector
        if (error != null && attemptedProjector != null) {
            val projectorError = error
            val textOnlyError = engineController.loadModel(path, config, null, draftPath)
            if (textOnlyError == null) {
                activeProjector = null
                warning = tr("Loaded WITHOUT vision: the projector {0} failed ({1}).", File(attemptedProjector).name, projectorError)
            } else {
                error = tr("{0} (with the projector: {1})", textOnlyError, projectorError)
            }
        }

        if (error != null) {
            modelRunRepository.markFailed(runId, error, warning)
            return error
        }

        val info = (engineState.value as? EngineState.Ready)?.info
        val actualProjector = info?.mmprojPath ?: activeProjector
        val actualDraft = info?.draftModelPath ?: draftPath
        warning = warning ?: info?.loadWarning
        modelRunRepository.markLoaded(runId, info?.loadSeconds, actualProjector, actualDraft, warning)
        settingsDataStore.updateLastModelPath(path)
        settingsDataStore.updateLastMmprojPath(actualProjector.orEmpty())
        return warning
    }

    fun unload() {
        viewModelScope.launch {
            engineController.unload()
            modelRunRepository.markCurrentUnloaded()
        }
    }

    fun delete(path: String) {
        viewModelScope.launch {
            val loaded = (engineController.state.value as? EngineState.Ready)?.info?.path
            if (loaded == path) {
                engineController.unload()
                modelRunRepository.markCurrentUnloaded()
            }
            val ok = modelManager.delete(path)
            _uiState.update { it.copy(message = if (ok) tr("Deleted") else tr("Could not delete the file")) }
            refresh()
        }
    }

    fun rename(path: String, name: String) {
        viewModelScope.launch {
            try {
                val renamed = modelManager.rename(path, name)
                _uiState.update { it.copy(message = tr("Renamed to {0}", renamed.name)) }
                refresh()
            } catch (e: Exception) {
                _uiState.update { it.copy(message = e.message ?: tr("Rename failed")) }
            }
        }
    }

    // MTP / "Guess ahead" settings. They moved here from Settings; same data-store calls, same limits.
    fun updateSpec(v: com.bigmoe.onedge.core.SpecSource) { viewModelScope.launch { settingsDataStore.updateSpec(v) } }
    fun updateDraftMax(v: Int) { viewModelScope.launch { settingsDataStore.updateDraftMax(v) } }
    fun updateMtpPMinPct(v: Int) { viewModelScope.launch { settingsDataStore.updateMtpPMinPct(v) } }
    fun updateSeparateMtpDraftEnabled(v: Boolean) { viewModelScope.launch { settingsDataStore.updateSeparateMtpDraftEnabled(v) } }

    fun setAutoLoad(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.updateAutoLoadLastModel(enabled) }
    }

    fun dismissMessage() {
        _uiState.update { it.copy(message = null) }
    }
}
