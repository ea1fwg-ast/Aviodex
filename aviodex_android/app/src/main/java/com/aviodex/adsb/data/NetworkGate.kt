package com.aviodex.adsb.data

import android.content.Context
import com.aviodex.adsb.model.AircraftRecord
import com.aviodex.adsb.notify.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

enum class SyncPhase {
    IDLE,
    SYNCING,
    LOCKED_OFFLINE
}

data class NetworkStatus(
    val phase: SyncPhase = SyncPhase.IDLE,
    val liveModeEnabled: Boolean = true,
    val activeLiveLabel: String = "",
    val syncedCount: Int = 0,
    val totalPending: Int = 0,
    val lastSyncMs: Long = 0L,
    val availableUpdate: UpdateInfo? = null,
    val updateDownloadState: UpdateDownloadState = UpdateDownloadState.Idle
)

data class SingleSyncResult(
    val photoUpdated: Boolean,
    val routeUpdated: Boolean
)

object NetworkGate {
    private const val NEGATIVE_COOLDOWN_MS = 5 * 60 * 1000L
    private val gateOpen = AtomicBoolean(false)
    private val abortEnrichment = AtomicBoolean(false)
    private val workerStarted = AtomicBoolean(false)
    private val queuedIcaos = ConcurrentHashMap.newKeySet<String>()
    private val negativePhotoBackoff = ConcurrentHashMap<String, Long>()
    private val negativeRouteBackoff = ConcurrentHashMap<String, Long>()
    private val liveQueue = Channel<Pair<Context, Pair<AvioDexRepository, String>>>(
        capacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _status = MutableStateFlow(NetworkStatus())
    val status: StateFlow<NetworkStatus> = _status.asStateFlow()

    fun isOpen(): Boolean = gateOpen.get()

    fun setLiveMode(enabled: Boolean) {
        _status.value = _status.value.copy(
            liveModeEnabled = enabled,
            activeLiveLabel = if (enabled) _status.value.activeLiveLabel else ""
        )
        if (!enabled) {
            queuedIcaos.clear()
            while (liveQueue.tryReceive().isSuccess) {
                // Drain queued items when user switches to strict offline
            }
            if (!gateOpen.get()) {
                _status.value = _status.value.copy(phase = SyncPhase.LOCKED_OFFLINE)
            }
        }
    }

    fun enqueueLiveEnrichment(
        context: Context,
        repository: AvioDexRepository,
        icao: String
    ) {
        if (!_status.value.liveModeEnabled) return
        val rec = repository.getRecord(icao) ?: return
        val now = System.currentTimeMillis()
        val needsPhoto = !hasValidOwnPhoto(rec) && !isInCooldown(negativePhotoBackoff, icao, now)
        val needsMeta = rec.typeCode.isEmpty() || rec.operatorName.isEmpty()
        val routeKey = "$icao:${rec.callsign}"
        val needsRoute = rec.callsign.isNotEmpty() && !rec.hasCurrentRoute && !isInCooldown(negativeRouteBackoff, routeKey, now)
        if (!needsPhoto && !needsMeta && !needsRoute) return

        ensureLiveWorkerStarted()
        if (queuedIcaos.add(icao)) {
            liveQueue.trySend(context.applicationContext to (repository to icao))
        }
    }

    private fun ensureLiveWorkerStarted() {
        if (!workerStarted.compareAndSet(false, true)) return
        workerScope.launch {
            for ((appCtx, pair) in liveQueue) {
                val (repo, icao) = pair
                queuedIcaos.remove(icao)
                if (!_status.value.liveModeEnabled || abortEnrichment.get()) continue
                val rec = repo.getRecord(icao) ?: continue
                if (!gateOpen.compareAndSet(false, true)) {
                    delay(300L)
                    continue
                }
                try {
                    if (!_status.value.liveModeEnabled) continue
                    _status.value = _status.value.copy(
                        phase = SyncPhase.SYNCING,
                        activeLiveLabel = rec.callsign.ifEmpty { rec.icao }
                    )
                    enrichSingleRecordInternal(appCtx, repo, rec, forcePhotoRefresh = false)
                } finally {
                    gateOpen.set(false)
                    _status.value = _status.value.copy(
                        phase = SyncPhase.LOCKED_OFFLINE,
                        activeLiveLabel = "",
                        lastSyncMs = System.currentTimeMillis()
                    )
                }
                delay(250L)
            }
        }
    }

    suspend fun runOneShotSync(
        context: Context,
        repository: AvioDexRepository,
        maxItems: Int = 60,
        clearBackoff: Boolean = true
    ) {
        if (clearBackoff) {
            negativePhotoBackoff.clear()
            negativeRouteBackoff.clear()
        }
        if (!gateOpen.compareAndSet(false, true)) return
        abortEnrichment.set(false)
        var foundUpdate: UpdateInfo? = _status.value.availableUpdate
        try {
            foundUpdate = UpdateChecker.checkLatestRelease(context.applicationContext) ?: foundUpdate
            OfflineAircraftDb.preload(context.applicationContext)
            repository.resolveOfflineBackfill()
            val pending = repository.getRecordsNeedingEnrichment(maxItems)
            _status.value = _status.value.copy(
                phase = SyncPhase.SYNCING,
                syncedCount = 0,
                totalPending = pending.size,
                availableUpdate = foundUpdate,
                activeLiveLabel = ""
            )
            var done = 0
            for (rec in pending) {
                if (abortEnrichment.get()) break
                enrichSingleRecordInternal(context.applicationContext, repository, rec, forcePhotoRefresh = false)
                done++
                _status.value = _status.value.copy(
                    phase = SyncPhase.SYNCING,
                    syncedCount = done,
                    totalPending = pending.size,
                    availableUpdate = foundUpdate
                )
                if (abortEnrichment.get()) break
                delay(180L)
            }
        } finally {
            gateOpen.set(false)
            _status.value = _status.value.copy(
                phase = SyncPhase.LOCKED_OFFLINE,
                availableUpdate = foundUpdate,
                activeLiveLabel = "",
                lastSyncMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun runSingleAircraftSync(
        context: Context,
        repository: AvioDexRepository,
        record: AircraftRecord,
        forcePhotoRefresh: Boolean = true
    ): SingleSyncResult {
        negativePhotoBackoff.remove(record.icao)
        negativeRouteBackoff.remove("${record.icao}:${record.callsign}")
        if (!acquireGateWithPreempt()) return SingleSyncResult(false, false)
        return try {
            _status.value = _status.value.copy(
                phase = SyncPhase.SYNCING,
                syncedCount = 0,
                totalPending = 1,
                activeLiveLabel = record.callsign.ifEmpty { record.icao }
            )
            val fresh = repository.getRecord(record.icao) ?: record
            enrichSingleRecordInternal(context.applicationContext, repository, fresh, forcePhotoRefresh)
        } finally {
            gateOpen.set(false)
            _status.value = _status.value.copy(
                phase = SyncPhase.LOCKED_OFFLINE,
                syncedCount = 1,
                totalPending = 1,
                activeLiveLabel = "",
                lastSyncMs = System.currentTimeMillis()
            )
        }
    }

    private suspend fun enrichSingleRecordInternal(
        appContext: Context,
        repository: AvioDexRepository,
        rec: AircraftRecord,
        forcePhotoRefresh: Boolean
    ): SingleSyncResult {
        if (!AircraftEnricher.tryBegin(rec.icao)) return SingleSyncResult(false, false)
        val now = System.currentTimeMillis()
        var photoUpdated = false
        var routeUpdated = false
        try {
            val needMeta = rec.typeCode.isEmpty() || rec.operatorName.isEmpty() || rec.registration.isEmpty()
            val meta = if (needMeta) AircraftEnricher.fetchHexDb(rec.icao) else null
            val tCode = meta?.typeCode?.ifEmpty { null } ?: rec.typeCode.ifEmpty { null }
            val reg = meta?.registration?.ifEmpty { null } ?: rec.registration

            val needPhoto = forcePhotoRefresh || (!hasValidOwnPhoto(rec) && !isInCooldown(negativePhotoBackoff, rec.icao, now))
            val photoHints = buildList {
                if (meta?.photoUrlHint?.isNotEmpty() == true) add(meta.photoUrlHint)
                if (meta?.photoThumbHint?.isNotEmpty() == true) add(meta.photoThumbHint)
            }
            val photo = if (needPhoto) {
                val res = AircraftEnricher.fetchPhoto(
                    context = appContext,
                    icao = rec.icao,
                    typeCode = tCode,
                    registration = reg,
                    fallbackUrls = photoHints,
                    forceRefresh = forcePhotoRefresh
                )
                if (res != null) {
                    negativePhotoBackoff.remove(rec.icao)
                    photoUpdated = true
                } else {
                    negativePhotoBackoff[rec.icao] = now
                }
                res
            } else null

            val routeKey = "${rec.icao}:${rec.callsign}"
            val needRoute = rec.callsign.isNotEmpty() &&
                (forcePhotoRefresh || (!rec.hasCurrentRoute && !isInCooldown(negativeRouteBackoff, routeKey, now)))
            val route = if (needRoute) {
                val res = AircraftEnricher.fetchRoute(rec.callsign)
                if (res != null) {
                    negativeRouteBackoff.remove(routeKey)
                    routeUpdated = true
                } else {
                    negativeRouteBackoff[routeKey] = now
                }
                res
            } else null

            if (meta != null || photo != null || route != null) {
                repository.applyEnrichment(rec.icao, meta, photo, route)
                repository.checkAndConsumeProgressionNotification()?.let { (rank, badges) ->
                    NotificationHelper.notifyProgressionUnlocked(appContext, rank, badges)
                }
            }
        } finally {
            AircraftEnricher.finish(rec.icao)
        }
        return SingleSyncResult(photoUpdated, routeUpdated)
    }

    suspend fun checkUpdateOnly(
        context: Context,
        overrideInstalledVersion: String? = null
    ): UpdateInfo? {
        if (!acquireGateWithPreempt()) return null
        return try {
            UpdateChecker.checkLatestRelease(context.applicationContext, overrideInstalledVersion)
        } finally {
            gateOpen.set(false)
            _status.value = _status.value.copy(
                phase = SyncPhase.LOCKED_OFFLINE,
                activeLiveLabel = "",
                lastSyncMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun runUpdateDownload(
        context: Context,
        update: UpdateInfo,
        enforceSameSignature: Boolean = true,
        enforceVersionUpgrade: Boolean = true
    ): Result<File> {
        if (!acquireGateWithPreempt()) {
            val msg = "La red está ocupada; inténtalo de nuevo"
            _status.value = _status.value.copy(updateDownloadState = UpdateDownloadState.Error(msg))
            return Result.failure(IllegalStateException(msg))
        }
        return try {
            _status.value = _status.value.copy(
                phase = SyncPhase.SYNCING,
                activeLiveLabel = "",
                updateDownloadState = UpdateDownloadState.Downloading(0)
            )
            val result = UpdateChecker.downloadAndVerifyApk(
                context = context.applicationContext,
                update = update,
                enforceSameSignature = enforceSameSignature,
                enforceVersionUpgrade = enforceVersionUpgrade,
                onProgress = { pct ->
                    _status.value = _status.value.copy(
                        updateDownloadState = UpdateDownloadState.Downloading(pct)
                    )
                },
                onVerifying = {
                    _status.value = _status.value.copy(
                        updateDownloadState = UpdateDownloadState.Verifying
                    )
                }
            )
            result.onSuccess { file ->
                _status.value = _status.value.copy(
                    updateDownloadState = UpdateDownloadState.ReadyToInstall(file)
                )
            }.onFailure { err ->
                _status.value = _status.value.copy(
                    updateDownloadState = UpdateDownloadState.Error(err.message ?: "Error al descargar")
                )
            }
            result
        } finally {
            gateOpen.set(false)
            _status.value = _status.value.copy(
                phase = SyncPhase.LOCKED_OFFLINE,
                lastSyncMs = System.currentTimeMillis()
            )
        }
    }

    fun markUpdateNeedsPermission(apkFile: File, needsPermission: Boolean) {
        _status.value = _status.value.copy(
            updateDownloadState = UpdateDownloadState.ReadyToInstall(apkFile, needsPermission)
        )
    }

    fun setDebugAvailableUpdate(update: UpdateInfo) {
        _status.value = _status.value.copy(
            availableUpdate = update,
            updateDownloadState = UpdateDownloadState.Idle
        )
    }

    private fun hasValidOwnPhoto(rec: AircraftRecord): Boolean {
        val p = rec.photoPath ?: return false
        val f = File(p)
        return f.exists() && f.length() > 1024
    }

    private fun isInCooldown(map: ConcurrentHashMap<String, Long>, key: String, nowMs: Long): Boolean {
        val last = map[key] ?: return false
        return (nowMs - last) < NEGATIVE_COOLDOWN_MS
    }

    private suspend fun acquireGateWithPreempt(): Boolean {
        abortEnrichment.set(true)
        var waitedMs = 0L
        while (!gateOpen.compareAndSet(false, true)) {
            if (waitedMs >= 10_000L) {
                abortEnrichment.set(false)
                return false
            }
            delay(100L)
            waitedMs += 100L
        }
        abortEnrichment.set(false)
        return true
    }
}
