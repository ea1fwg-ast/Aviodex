package com.aviodex.adsb.data

import android.content.Context
import com.aviodex.adsb.model.AircraftRecord
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

enum class SyncPhase {
    IDLE,
    SYNCING,
    LOCKED_OFFLINE
}

data class NetworkStatus(
    val phase: SyncPhase = SyncPhase.IDLE,
    val syncedCount: Int = 0,
    val totalPending: Int = 0,
    val lastSyncMs: Long = 0L,
    val availableUpdate: UpdateInfo? = null
)

object NetworkGate {
    private val gateOpen = AtomicBoolean(false)
    private val _status = MutableStateFlow(NetworkStatus())
    val status: StateFlow<NetworkStatus> = _status.asStateFlow()

    fun isOpen(): Boolean = gateOpen.get()

    suspend fun runOneShotSync(
        context: Context,
        repository: AvioDexRepository,
        maxItems: Int = 40
    ) {
        if (!gateOpen.compareAndSet(false, true)) return
        var foundUpdate: UpdateInfo? = _status.value.availableUpdate
        try {
            foundUpdate = UpdateChecker.checkLatestRelease(context.applicationContext) ?: foundUpdate
            OfflineAircraftDb.preload(context.applicationContext)
            repository.resolveOfflineBackfill()
            val pending = repository.getRecordsNeedingEnrichment(maxItems)
            _status.value = NetworkStatus(
                phase = SyncPhase.SYNCING,
                syncedCount = 0,
                totalPending = pending.size,
                availableUpdate = foundUpdate
            )
            var done = 0
            for (rec in pending) {
                if (!AircraftEnricher.tryBegin(rec.icao)) continue
                try {
                    val meta = if (rec.typeCode.isEmpty() || rec.operatorName.isEmpty()) {
                        AircraftEnricher.fetchHexDb(rec.icao)
                    } else null
                    val tCode = meta?.typeCode?.ifEmpty { null } ?: rec.typeCode.ifEmpty { null }
                    val reg = meta?.registration?.ifEmpty { null } ?: rec.registration
                    val photo = if (rec.photoPath == null) {
                        AircraftEnricher.fetchPhoto(
                            context.applicationContext,
                            rec.icao,
                            tCode,
                            registration = reg,
                            fallbackUrl = meta?.photoUrlHint ?: ""
                        )
                    } else null
                    if (meta != null || photo != null) {
                        repository.applyEnrichment(rec.icao, meta, photo)
                    }
                    done++
                    _status.value = NetworkStatus(
                        phase = SyncPhase.SYNCING,
                        syncedCount = done,
                        totalPending = pending.size,
                        availableUpdate = foundUpdate
                    )
                    delay(120L)
                } finally {
                    AircraftEnricher.finish(rec.icao)
                }
            }
        } finally {
            gateOpen.set(false)
            _status.value = _status.value.copy(
                phase = SyncPhase.LOCKED_OFFLINE,
                lastSyncMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun runSingleAircraftSync(
        context: Context,
        repository: AvioDexRepository,
        record: AircraftRecord
    ): Boolean {
        if (!gateOpen.compareAndSet(false, true)) return false
        return try {
            _status.value = _status.value.copy(phase = SyncPhase.SYNCING, syncedCount = 0, totalPending = 1)
            if (!AircraftEnricher.tryBegin(record.icao)) return false
            try {
                val meta = if (record.typeCode.isEmpty() || record.operatorName.isEmpty()) {
                    AircraftEnricher.fetchHexDb(record.icao)
                } else null
                val tCode = meta?.typeCode?.ifEmpty { null } ?: record.typeCode.ifEmpty { null }
                val reg = meta?.registration?.ifEmpty { null } ?: record.registration
                val photo = AircraftEnricher.fetchPhoto(
                    context.applicationContext,
                    record.icao,
                    tCode,
                    registration = reg,
                    fallbackUrl = meta?.photoUrlHint ?: ""
                )
                if (meta != null || photo != null) {
                    repository.applyEnrichment(record.icao, meta, photo)
                }
                photo != null
            } finally {
                AircraftEnricher.finish(record.icao)
            }
        } finally {
            gateOpen.set(false)
            _status.value = _status.value.copy(
                phase = SyncPhase.LOCKED_OFFLINE,
                syncedCount = 1,
                totalPending = 1,
                lastSyncMs = System.currentTimeMillis()
            )
        }
    }
}
