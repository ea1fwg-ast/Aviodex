package com.aviodex.adsb.data

import android.content.Context
import com.aviodex.adsb.model.AircraftRecord
import com.aviodex.adsb.notify.NotificationHelper
import com.aviodex.adsb.ui.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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
    private val openLeases = AtomicInteger(0)
    private val batchRunning = AtomicBoolean(false)
    private val abortEnrichment = AtomicBoolean(false)
    private val otaExclusive = AtomicBoolean(false)
    private val livePendingCount = AtomicInteger(0)
    private val photoWorkerStarted = AtomicBoolean(false)

    private val routeSemaphore = Semaphore(2)
    private val photoSemaphore = Semaphore(1)

    private val queuedRoutes = ConcurrentHashMap.newKeySet<String>()
    private val queuedPhotos = ConcurrentHashMap.newKeySet<String>()
    private val negativePhotoBackoff = ConcurrentHashMap<String, Long>()
    private val negativeRouteBackoff = ConcurrentHashMap<String, Long>()

    private val livePhotoQueue = Channel<Pair<Context, Pair<AvioDexRepository, String>>>(
        capacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _status = MutableStateFlow(NetworkStatus())
    val status: StateFlow<NetworkStatus> = _status.asStateFlow()

    fun isOpen(): Boolean = openLeases.get() > 0

    private fun acquireLease(label: String = "") {
        openLeases.incrementAndGet()
        _status.value = _status.value.copy(
            phase = SyncPhase.SYNCING,
            activeLiveLabel = if (label.isNotEmpty()) label else _status.value.activeLiveLabel
        )
    }

    private fun releaseLease() {
        val remaining = openLeases.decrementAndGet().coerceAtLeast(0)
        if (remaining == 0) {
            _status.value = _status.value.copy(
                phase = SyncPhase.LOCKED_OFFLINE,
                activeLiveLabel = "",
                lastSyncMs = System.currentTimeMillis()
            )
        }
    }

    fun setLiveMode(enabled: Boolean) {
        _status.value = _status.value.copy(
            liveModeEnabled = enabled,
            activeLiveLabel = if (enabled) _status.value.activeLiveLabel else ""
        )
        if (!enabled) {
            queuedRoutes.clear()
            queuedPhotos.clear()
            while (livePhotoQueue.tryReceive().isSuccess) {
                // Drain queued items when user switches to strict offline
            }
            if (openLeases.get() == 0) {
                _status.value = _status.value.copy(phase = SyncPhase.LOCKED_OFFLINE)
            }
        }
    }

    fun enqueueLiveEnrichment(
        context: Context,
        repository: AvioDexRepository,
        icao: String
    ) {
        if (!_status.value.liveModeEnabled || otaExclusive.get()) return
        val appCtx = context.applicationContext
        val rec = repository.getRecord(icao) ?: return
        val now = System.currentTimeMillis()

        // 1. Fast Route Lane: resolve callsign (by ICAO if empty) + route immediately without waiting for photos/history
        val routeKey = "$icao:${rec.callsign}"
        val needsRoute = !rec.hasCurrentRoute && !isInCooldown(negativeRouteBackoff, routeKey, now)
        if (needsRoute && queuedRoutes.add(routeKey)) {
            workerScope.launch {
                livePendingCount.incrementAndGet()
                try {
                    routeSemaphore.withPermit {
                        if (!_status.value.liveModeEnabled || otaExclusive.get()) return@withPermit
                        val latest = repository.getRecord(icao) ?: return@withPermit
                        if (latest.hasCurrentRoute) return@withPermit
                        val label = latest.callsign.ifEmpty { latest.icao }
                        acquireLease(label)
                        try {
                            resolveRouteInternal(appCtx, repository, icao, latest.callsign)
                        } finally {
                            releaseLease()
                        }
                    }
                } finally {
                    queuedRoutes.remove(routeKey)
                    livePendingCount.decrementAndGet()
                }
            }
        }

        // 2. Live Photo/Meta Lane: queued cleanly without dropping on busy gate
        val needsPhoto = !hasValidOwnPhoto(rec) && !isInCooldown(negativePhotoBackoff, icao, now)
        val needsMeta = rec.typeCode.isEmpty() || rec.operatorName.isEmpty() || rec.registration.isEmpty()
        if ((needsPhoto || needsMeta) && queuedPhotos.add(icao)) {
            ensurePhotoWorkerStarted()
            livePhotoQueue.trySend(appCtx to (repository to icao))
        }
    }

    private fun ensurePhotoWorkerStarted() {
        if (!photoWorkerStarted.compareAndSet(false, true)) return
        workerScope.launch {
            for ((appCtx, pair) in livePhotoQueue) {
                val (repo, icao) = pair
                queuedPhotos.remove(icao)
                if (!_status.value.liveModeEnabled || abortEnrichment.get() || otaExclusive.get()) continue
                val rec = repo.getRecord(icao) ?: continue
                livePendingCount.incrementAndGet()
                try {
                    photoSemaphore.withPermit {
                        if (!_status.value.liveModeEnabled || otaExclusive.get()) return@withPermit
                        val fresh = repo.getRecord(icao) ?: rec
                        acquireLease(fresh.callsign.ifEmpty { fresh.icao })
                        try {
                            enrichPhotoAndMetaInternal(appCtx, repo, fresh, forcePhotoRefresh = false)
                        } finally {
                            releaseLease()
                        }
                    }
                } finally {
                    livePendingCount.decrementAndGet()
                }
                delay(150L)
            }
        }
    }

    suspend fun runOneShotSync(
        context: Context,
        repository: AvioDexRepository,
        maxItems: Int = 25,
        clearBackoff: Boolean = true,
        userInitiated: Boolean = false
    ) {
        if (!userInitiated && !_status.value.liveModeEnabled) return
        if (otaExclusive.get() || !batchRunning.compareAndSet(false, true)) return
        if (clearBackoff) {
            negativePhotoBackoff.clear()
            negativeRouteBackoff.clear()
        }
        abortEnrichment.set(false)
        val appCtx = context.applicationContext
        var foundUpdate: UpdateInfo? = _status.value.availableUpdate
        acquireLease()
        try {
            foundUpdate = UpdateChecker.checkLatestRelease(appCtx) ?: foundUpdate
            OfflineAircraftDb.preload(appCtx)
            repository.resolveOfflineBackfill()
            val pending = repository.getRecordsNeedingEnrichment(maxItems)
            _status.value = _status.value.copy(
                syncedCount = 0,
                totalPending = pending.size,
                availableUpdate = foundUpdate,
                activeLiveLabel = ""
            )

            // Pass 1: Fast Routes First (up to 2 concurrent, including live aircraft still missing RF callsign)
            val routeTargets = pending.filter { !it.hasCurrentRoute && (it.callsign.isNotEmpty() || repository.isLive(it.icao)) }
            if (routeTargets.isNotEmpty()) {
                coroutineScope {
                    routeTargets.map { rec ->
                        async {
                            if (abortEnrichment.get() || otaExclusive.get()) return@async
                            if (!userInitiated && !_status.value.liveModeEnabled) return@async
                            routeSemaphore.withPermit {
                                if (abortEnrichment.get() || otaExclusive.get()) return@withPermit
                                if (!userInitiated && !_status.value.liveModeEnabled) return@withPermit
                                val latest = repository.getRecord(rec.icao) ?: rec
                                resolveRouteInternal(appCtx, repository, latest.icao, latest.callsign)
                            }
                        }
                    }.awaitAll()
                }
            }

            // Pass 2: Photos & Metadata (yields cleanly whenever live aircraft arrive)
            var done = 0
            for (rec in pending) {
                if (abortEnrichment.get() || otaExclusive.get()) break
                if (!userInitiated && !_status.value.liveModeEnabled) break
                while (livePendingCount.get() > 0 && !abortEnrichment.get() && !otaExclusive.get()) {
                    delay(150L)
                }
                if (abortEnrichment.get() || otaExclusive.get()) break
                photoSemaphore.withPermit {
                    val fresh = repository.getRecord(rec.icao) ?: rec
                    enrichPhotoAndMetaInternal(appCtx, repository, fresh, forcePhotoRefresh = false)
                }
                done++
                _status.value = _status.value.copy(
                    syncedCount = done,
                    totalPending = pending.size,
                    availableUpdate = foundUpdate
                )
                if (abortEnrichment.get() || otaExclusive.get()) break
                delay(120L)
            }
        } finally {
            batchRunning.set(false)
            _status.value = _status.value.copy(availableUpdate = foundUpdate)
            releaseLease()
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
        if (otaExclusive.get()) return SingleSyncResult(false, false)
        val appCtx = context.applicationContext
        acquireLease(record.callsign.ifEmpty { record.icao })
        return try {
            _status.value = _status.value.copy(
                syncedCount = 0,
                totalPending = 1
            )
            val fresh = repository.getRecord(record.icao) ?: record
            coroutineScope {
                val routeDeferred = async {
                    routeSemaphore.withPermit {
                        resolveRouteInternal(appCtx, repository, fresh.icao, fresh.callsign, force = true)
                    }
                }
                val photoDeferred = async {
                    photoSemaphore.withPermit {
                        enrichPhotoAndMetaInternal(appCtx, repository, fresh, forcePhotoRefresh)
                    }
                }
                val routeOk = routeDeferred.await()
                val photoOk = photoDeferred.await()
                SingleSyncResult(photoUpdated = photoOk, routeUpdated = routeOk)
            }
        } finally {
            _status.value = _status.value.copy(syncedCount = 1, totalPending = 1)
            releaseLease()
        }
    }

    private suspend fun resolveRouteInternal(
        appContext: Context,
        repository: AvioDexRepository,
        icao: String,
        initialCallsign: String,
        force: Boolean = false
    ): Boolean {
        val routeKey = "$icao:$initialCallsign"
        val now = System.currentTimeMillis()
        if (!force && isInCooldown(negativeRouteBackoff, routeKey, now)) return false
        if (!AircraftEnricher.tryBeginRoute(routeKey)) return false
        return try {
            var resolvedCallsign = initialCallsign.trim().uppercase()
            if (resolvedCallsign.isEmpty()) {
                val live = AircraftEnricher.fetchLiveCallsignByHex(icao)
                if (live != null) {
                    resolvedCallsign = live.callsign
                    repository.updateLiveCallsign(icao, live.callsign, live.registration, live.typeCode)
                }
            }
            if (resolvedCallsign.isEmpty()) {
                negativeRouteBackoff[routeKey] = now
                return false
            }
            val route = AircraftEnricher.fetchRoute(resolvedCallsign)
            if (route != null) {
                negativeRouteBackoff.remove(routeKey)
                negativeRouteBackoff.remove("$icao:$resolvedCallsign")
                repository.applyEnrichment(icao, null, null, route)
                repository.checkAndConsumeProgressionNotification()?.let { (rank, badges) ->
                    NotificationHelper.notifyProgressionUnlocked(appContext, rank, badges)
                }
                true
            } else {
                negativeRouteBackoff[routeKey] = now
                false
            }
        } finally {
            AircraftEnricher.finishRoute(routeKey)
        }
    }

    private suspend fun enrichPhotoAndMetaInternal(
        appContext: Context,
        repository: AvioDexRepository,
        rec: AircraftRecord,
        forcePhotoRefresh: Boolean
    ): Boolean {
        if (!AircraftEnricher.tryBeginPhoto(rec.icao)) return false
        val now = System.currentTimeMillis()
        var photoUpdated = false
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

            if (meta != null || photo != null) {
                repository.applyEnrichment(rec.icao, meta, photo, null)
                repository.checkAndConsumeProgressionNotification()?.let { (rank, badges) ->
                    NotificationHelper.notifyProgressionUnlocked(appContext, rank, badges)
                }
            }
        } finally {
            AircraftEnricher.finishPhoto(rec.icao)
        }
        return photoUpdated
    }

    suspend fun checkUpdateOnly(
        context: Context,
        overrideInstalledVersion: String? = null
    ): UpdateInfo? {
        if (!acquireExclusiveOtaLease()) return null
        return try {
            UpdateChecker.checkLatestRelease(context.applicationContext, overrideInstalledVersion)
        } finally {
            releaseExclusiveOtaLease()
        }
    }

    suspend fun runUpdateDownload(
        context: Context,
        update: UpdateInfo,
        enforceSameSignature: Boolean = true,
        enforceVersionUpgrade: Boolean = true
    ): Result<File> {
        if (!acquireExclusiveOtaLease()) {
            val msg = tr("La red está ocupada; inténtalo de nuevo", "Network is busy; please try again")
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
                    updateDownloadState = UpdateDownloadState.Error(err.message ?: tr("Error al descargar", "Download error"))
                )
            }
            result
        } finally {
            releaseExclusiveOtaLease()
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

    private suspend fun acquireExclusiveOtaLease(): Boolean {
        if (!otaExclusive.compareAndSet(false, true)) return false
        abortEnrichment.set(true)
        var waitedMs = 0L
        while (openLeases.get() > 0) {
            if (waitedMs >= 6_000L) {
                abortEnrichment.set(false)
                otaExclusive.set(false)
                return false
            }
            delay(100L)
            waitedMs += 100L
        }
        abortEnrichment.set(false)
        acquireLease()
        return true
    }

    private fun releaseExclusiveOtaLease() {
        releaseLease()
        otaExclusive.set(false)
    }
}
