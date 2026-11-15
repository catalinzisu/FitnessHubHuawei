package ro.fitnesshub.data.huawei

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeToSequence
import java.io.InputStream

/** One reading from "health detail data": [key] says what it is (e.g. "STRESS"); times in epoch millis (UTC). */
data class HuaweiSample(val key: String, val start: Long, val end: Long, val value: String)

/** One minute from "sport per minute merged data". [calories] are small calories (1 kcal = 1000). */
data class HuaweiMinute(val start: Long, val steps: Long, val distanceMeters: Double, val calories: Double)

/**
 * Reads the JSON files of a HUAWEI Health data export (Settings > Privacy > Export data in the
 * Huawei Health app). Each file is one big JSON array, up to ~50 MB, so it is read as a stream:
 * one record at a time, never the whole file in memory (kotlinx.serialization decodeToSequence).
 * Only the fields the app uses are declared below; everything else is skipped.
 */
object HuaweiExportReader {

    private val json = Json { ignoreUnknownKeys = true }

    /** A "health detail data*.json" file: calls [onSample] for every reading in it. */
    @OptIn(ExperimentalSerializationApi::class)
    fun readHealthDetail(input: InputStream, onSample: (HuaweiSample) -> Unit) {
        json.decodeToSequence<HealthRecordJson>(input, DecodeSequenceMode.ARRAY_WRAPPED).forEach { record ->
            record.samplePoints.forEach { onSample(HuaweiSample(it.key, it.startTime, it.endTime, it.value)) }
        }
    }

    /** A "sport per minute merged data*.json" file: calls [onMinute] for every minute in it. */
    @OptIn(ExperimentalSerializationApi::class)
    fun readSportPerMinute(input: InputStream, onMinute: (HuaweiMinute) -> Unit) {
        json.decodeToSequence<SportDayJson>(input, DecodeSequenceMode.ARRAY_WRAPPED).forEach { day ->
            day.sportDataUserData.forEach { minute ->
                onMinute(
                    HuaweiMinute(
                        start = minute.startTime,
                        steps = minute.sportBasicInfos.sumOf { it.steps },
                        distanceMeters = minute.sportBasicInfos.sumOf { it.distance },
                        calories = minute.sportBasicInfos.sumOf { it.calorie },
                    ),
                )
            }
        }
    }

    // ---- The parts of Huawei's JSON that are used ----

    @Serializable
    private data class HealthRecordJson(val samplePoints: List<SamplePointJson> = emptyList())

    @Serializable
    private data class SamplePointJson(
        val key: String = "",
        val startTime: Long = 0,
        val endTime: Long = 0,
        val value: String = "",
    )

    @Serializable
    private data class SportDayJson(val sportDataUserData: List<SportMinuteJson> = emptyList())

    @Serializable
    private data class SportMinuteJson(val startTime: Long = 0, val sportBasicInfos: List<SportBasicJson> = emptyList())

    @Serializable
    private data class SportBasicJson(val steps: Long = 0, val distance: Double = 0.0, val calorie: Double = 0.0)
}
