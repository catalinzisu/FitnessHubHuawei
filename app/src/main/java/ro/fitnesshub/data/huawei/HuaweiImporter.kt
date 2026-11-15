package ro.fitnesshub.data.huawei

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ro.fitnesshub.data.HealthRepository
import ro.fitnesshub.data.db.StressDao
import ro.fitnesshub.data.db.StressDayEntity
import ro.fitnesshub.data.health.HealthPermissions
import ro.fitnesshub.util.AppLog
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What the import is doing, for the Settings row. */
sealed interface HuaweiImportState {
    data object Idle : HuaweiImportState

    /** [done] of [total] units of [step] (files read, batches written, days refreshed). */
    data class Running(val step: Step, val done: Int, val total: Int) : HuaweiImportState

    data class Done(val days: Int, val nights: Int, val heartRateReadings: Int) : HuaweiImportState

    data class Failed(val reason: Reason) : HuaweiImportState

    enum class Step { Reading, Writing, Refreshing }

    enum class Reason {
        /** The folder has no "health detail data" / "sport per minute" JSON files. */
        NoExportFiles,

        /** Health Connect refused to write: a permission was taken back. */
        NoPermission,

        /** A file couldn't be read (e.g. a file from the export that isn't valid JSON). */
        Unreadable,
    }
}

/**
 * Imports the history from a HUAWEI Health data export into Health Connect, so the app (and other
 * apps) can use months of watch data recorded before Fitness Hub was installed:
 *  1. Reading: every JSON file in the picked folder is streamed through [HuaweiExportReader] into a
 *     [HuaweiImportBuilder] (pure code, unit-tested).
 *  2. Writing: the result is written to Health Connect as heart rate, resting heart rate, sleep with
 *     stages, steps, distance, active calories, SpO2 and weight. Stress, which Health Connect has no
 *     type for, goes into the app's own stress_day table.
 *  3. Refreshing: the daily totals in Room are re-read for every imported day (Today, the coach).
 * Every record has a client id, so importing the same export again updates instead of duplicating.
 * Runs in its own scope: leaving Settings doesn't stop it. Nothing is sent anywhere.
 */
class HuaweiImporter(
    private val context: Context,
    private val healthRepository: HealthRepository,
    private val stressDao: StressDao,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    private val _state = MutableStateFlow<HuaweiImportState>(HuaweiImportState.Idle)
    val state: StateFlow<HuaweiImportState> = _state.asStateFlow()

    /** Writing the history needs the write permissions; showing it afterwards needs the read ones. */
    suspend fun hasPermissions(): Boolean =
        client.permissionController.getGrantedPermissions().containsAll(PERMISSIONS)

    /** Starts importing the export folder the user picked; ignored while an import is running. */
    fun start(folder: Uri) {
        if (_state.value is HuaweiImportState.Running) return
        _state.value = HuaweiImportState.Running(HuaweiImportState.Step.Reading, 0, 1)
        scope.launch {
            _state.value = try {
                import(folder)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                AppLog.e(TAG, "Health Connect refused the import", e)
                HuaweiImportState.Failed(HuaweiImportState.Reason.NoPermission)
            } catch (e: Exception) {
                // IOException, or JSON that isn't in Huawei's format.
                AppLog.e(TAG, "Import failed", e)
                HuaweiImportState.Failed(HuaweiImportState.Reason.Unreadable)
            }
        }
    }

    private suspend fun import(folder: Uri): HuaweiImportState {
        val zone = ZoneId.systemDefault()
        val files = exportFiles(folder)
        if (files.isEmpty()) return HuaweiImportState.Failed(HuaweiImportState.Reason.NoExportFiles)

        // 1. Reading
        val builder = HuaweiImportBuilder(zone)
        files.forEachIndexed { index, file ->
            _state.value = HuaweiImportState.Running(HuaweiImportState.Step.Reading, index, files.size)
            val input = context.contentResolver.openInputStream(file.uri) ?: throw IOException("Cannot open ${file.name}")
            input.use {
                when (file.kind) {
                    FileKind.HealthDetail -> HuaweiExportReader.readHealthDetail(it, builder::add)
                    FileKind.SportPerMinute -> HuaweiExportReader.readSportPerMinute(it, builder::add)
                }
            }
        }
        val data = builder.build()
        AppLog.i(TAG, "Read ${files.size} files: ${data.days.size} days, ${data.sleepNights.size} nights")

        // 2. Writing, in batches: one call to Health Connect may only carry so much. A day of heart
        // rate holds hundreds of readings, so those records go a few at a time.
        val (heartRate, others) = records(data, zone).partition { it is HeartRateRecord }
        val batches = heartRate.chunked(HEART_RATE_BATCH) + others.chunked(BATCH)
        batches.forEachIndexed { index, batch ->
            _state.value = HuaweiImportState.Running(HuaweiImportState.Step.Writing, index, batches.size)
            client.insertRecords(batch)
        }
        stressDao.upsertAll(data.stressDays.map { StressDayEntity(it.date.toString(), it.average, it.readings) })

        // 3. Refreshing the daily totals the screens read
        val days = data.days.filter { !it.isAfter(LocalDate.now(zone)) }.sorted()
        days.forEachIndexed { index, day ->
            _state.value = HuaweiImportState.Running(HuaweiImportState.Step.Refreshing, index, days.size)
            healthRepository.syncDay(day)
        }
        AppLog.i(TAG, "Import done: ${batches.sumOf { it.size }} records, ${data.stressDays.size} stress days")
        return HuaweiImportState.Done(days.size, data.sleepNights.size, data.heartRate.values.sumOf { it.size })
    }

    // ---- The export's files ----

    private enum class FileKind { HealthDetail, SportPerMinute }

    private class ExportFile(val name: String, val uri: Uri, val kind: FileKind)

    /**
     * The JSON files the import uses, anywhere under the picked folder (the export unpacks into
     * sub-folders such as "Health detail data & description"). Uses the Storage Access Framework:
     * the user picks the folder, and the app may read only that folder.
     */
    private fun exportFiles(tree: Uri): List<ExportFile> {
        val found = mutableListOf<ExportFile>()
        val folders = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree)))
        while (folders.isNotEmpty()) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folders.removeFirst())
            val columns = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            context.contentResolver.query(children, columns, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val name = cursor.getString(1).orEmpty()
                    if (cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        folders += id
                        continue
                    }
                    val lower = name.lowercase()
                    val kind = when {
                        !lower.endsWith(".json") -> null
                        lower.startsWith("health detail data") -> FileKind.HealthDetail
                        lower.startsWith("sport per minute merged data") -> FileKind.SportPerMinute
                        else -> null
                    }
                    if (kind != null) found += ExportFile(name, DocumentsContract.buildDocumentUriUsingTree(tree, id), kind)
                }
            }
        }
        return found.sortedBy { it.name }
    }

    // ---- Health Connect records ----

    /** Every record to write. Ids start with "huawei-" so the import's records are easy to recognise. */
    private fun records(data: HuaweiImportData, zone: ZoneId): List<Record> = buildList {
        val rules = zone.rules
        fun at(millis: Long): Instant = Instant.ofEpochMilli(millis)
        fun meta(id: String) = Metadata.autoRecorded(device = WATCH, clientRecordId = "huawei-$id", clientRecordVersion = 1)

        data.heartRate.forEach { (date, readings) ->
            val start = at(readings.first().time)
            val end = at(readings.last().time + 1_000) // must be after the last sample
            add(
                HeartRateRecord(
                    startTime = start, startZoneOffset = rules.getOffset(start),
                    endTime = end, endZoneOffset = rules.getOffset(end),
                    samples = readings.map { HeartRateRecord.Sample(at(it.time), it.value.toLong()) },
                    metadata = meta("hr-$date"),
                ),
            )
        }
        data.restingHeartRate.forEach {
            add(RestingHeartRateRecord(at(it.time), rules.getOffset(at(it.time)), it.value.toLong(), meta("rhr-${it.time}")))
        }
        data.sleepNights.forEach { night ->
            val start = at(night.start)
            val end = at(night.end)
            add(
                SleepSessionRecord(
                    startTime = start, startZoneOffset = rules.getOffset(start),
                    endTime = end, endZoneOffset = rules.getOffset(end),
                    metadata = meta("sleep-${night.start}"),
                    stages = stages(night.segments),
                ),
            )
        }
        data.activityHours.forEach { hour ->
            val start = at(hour.start)
            val end = at(hour.start + 3_600_000)
            val startOffset = rules.getOffset(start)
            val endOffset = rules.getOffset(end)
            if (hour.steps > 0) add(StepsRecord(start, startOffset, end, endOffset, hour.steps, meta("steps-${hour.start}")))
            if (hour.distanceMeters > 0) {
                add(DistanceRecord(start, startOffset, end, endOffset, Length.meters(hour.distanceMeters), meta("dist-${hour.start}")))
            }
            if (hour.kcal > 0) {
                add(ActiveCaloriesBurnedRecord(start, startOffset, end, endOffset, Energy.kilocalories(hour.kcal), meta("kcal-${hour.start}")))
            }
        }
        data.oxygenSaturation.forEach {
            add(OxygenSaturationRecord(at(it.time), rules.getOffset(at(it.time)), Percentage(it.value), meta("spo2-${it.time}")))
        }
        data.weightKg.forEach {
            add(WeightRecord(at(it.time), rules.getOffset(at(it.time)), Mass.kilograms(it.value), meta("weight-${it.time}")))
        }
    }

    /** Health Connect rejects overlapping stages, so a stage that starts inside the previous one is cut. */
    private fun stages(segments: List<SleepSegment>): List<SleepSessionRecord.Stage> {
        val result = mutableListOf<SleepSessionRecord.Stage>()
        var previousEnd = Long.MIN_VALUE
        for (segment in segments) {
            val start = maxOf(segment.start, previousEnd)
            if (segment.end <= start) continue
            val type = when (segment.stage) {
                SleepStage.Light -> SleepSessionRecord.STAGE_TYPE_LIGHT
                SleepStage.Deep -> SleepSessionRecord.STAGE_TYPE_DEEP
                SleepStage.Rem -> SleepSessionRecord.STAGE_TYPE_REM
                SleepStage.Awake -> SleepSessionRecord.STAGE_TYPE_AWAKE
            }
            result += SleepSessionRecord.Stage(Instant.ofEpochMilli(start), Instant.ofEpochMilli(segment.end), type)
            previousEnd = segment.end
        }
        return result
    }

    companion object {
        val PERMISSIONS: Set<String> = HealthPermissions.IMPORT_WRITE + HealthPermissions.READ

        private const val TAG = "HuaweiImport"
        private const val BATCH = 200
        private const val HEART_RATE_BATCH = 10
        private val WATCH = Device(type = Device.TYPE_WATCH, manufacturer = "HUAWEI")
    }
}
