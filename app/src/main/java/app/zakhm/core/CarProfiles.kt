package app.zakhm.core

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** How the phone sits in a car. [forward] is null until it has been learned. */
data class MountCalibration(val up: Vec3, val forward: Vec3?)

/** What a car said about itself. Cars with the same [key] are treated as the same car. */
data class CarIdentity(val key: String, val suggestedName: String) {
    /** The VIN, when that's how this car identified itself. */
    val vin: String? get() = vinOf(key)

    companion object {
        const val VIN_NAME_LENGTH = 6
        private const val VIN_PREFIX = "vin:"

        /** The VIN inside an identity key, if it holds one. */
        fun vinOf(key: String?): String? = key?.takeIf { it.startsWith(VIN_PREFIX) }?.removePrefix(VIN_PREFIX)

        /** Unique to one car. */
        fun fromVin(vin: String, name: String = "Car ${vin.takeLast(VIN_NAME_LENGTH)}") =
            CarIdentity("$VIN_PREFIX$vin", name)

        /** Shared by every car of that model and year, as Android Auto doesn't expose a VIN. */
        fun fromModel(make: String, model: String, year: Int?): CarIdentity {
            val yearText = year?.takeIf { it > 0 }?.toString()
            val key = listOfNotNull(make, model, yearText).joinToString("|") { it.trim().lowercase() }
            return CarIdentity("model:$key", listOfNotNull(make.trim(), model.trim(), yearText).joinToString(" "))
        }
    }
}

data class CarProfile(
    val id: String,
    val name: String,
    val identityKey: String? = null,
    val input: SpeedInput = SpeedInput.PHONE,
    val obdAddress: String? = null,
    val mount: MountCalibration? = null,
    val peaks: Peaks = Peaks(),
    val theme: CarTheme = CarTheme.DEFAULT,
    val learned: LearnedCar = LearnedCar(),
    /** The car's own Bluetooth (its stereo), which recognises it when the phone connects, without OBD or Android Auto. */
    val bluetoothAddress: String? = null,
    /** That Bluetooth device's name, to show while it's out of range. */
    val bluetoothName: String? = null,
)

/** The saved cars and which one is in use. There is always at least one. */
class CarRegistry(
    cars: List<CarProfile>,
    activeId: String?,
    private val newId: () -> String,
) {
    private val saved = cars.toMutableList()
    private var activeCarId: String

    init {
        if (saved.isEmpty()) saved += CarProfile(newId(), DEFAULT_NAME)
        activeCarId = saved.firstOrNull { it.id == activeId }?.id ?: saved.first().id
    }

    val cars: List<CarProfile> get() = saved.toList()
    val active: CarProfile get() = saved.first { it.id == activeCarId }

    fun add(name: String): CarProfile {
        val car = CarProfile(newId(), cleanName(name), input = active.input, obdAddress = active.obdAddress)
        saved += car
        activeCarId = car.id
        return car
    }

    fun select(id: String): Boolean {
        if (saved.none { it.id == id }) return false
        activeCarId = id
        return true
    }

    fun rename(id: String, name: String) {
        val i = saved.indexOfFirst { it.id == id }
        if (i >= 0) saved[i] = saved[i].copy(name = cleanName(name))
    }

    /** Removes a car, except the last one. Returns true if the active car changed. */
    fun delete(id: String): Boolean {
        if (saved.size <= 1 || saved.none { it.id == id }) return false
        saved.removeAll { it.id == id }
        if (activeCarId != id) return false
        activeCarId = saved.first().id
        return true
    }

    fun updateActive(change: (CarProfile) -> CarProfile) = update(activeCarId, change)

    /** Changes the car with [id]. Does nothing if it was deleted meanwhile. */
    fun update(id: String, change: (CarProfile) -> CarProfile) {
        val i = saved.indexOfFirst { it.id == id }
        if (i >= 0) saved[i] = change(saved[i]).copy(id = id)
    }

    /** Makes the car linked to this Bluetooth device active. Null if no car is linked to it. */
    fun selectByBluetooth(address: String): CarProfile? {
        val car = saved.firstOrNull { it.bluetoothAddress.equals(address, ignoreCase = true) } ?: return null
        activeCarId = car.id
        return car
    }

    /** Links a Bluetooth device to the active car. A device belongs to one car, so any other link to it goes. */
    fun linkBluetooth(address: String, name: String) {
        for (i in saved.indices) {
            if (saved[i].bluetoothAddress.equals(address, ignoreCase = true)) saved[i] = saved[i].copy(bluetoothAddress = null, bluetoothName = null)
        }
        updateActive { it.copy(bluetoothAddress = address, bluetoothName = name) }
    }

    fun unlinkBluetooth() = updateActive { it.copy(bluetoothAddress = null, bluetoothName = null) }

    /** Makes the car saved with [identity] active. Null if no saved car has it, which is the user's call. */
    fun selectKnown(identity: CarIdentity): CarProfile? {
        val car = saved.firstOrNull { it.identityKey == identity.key } ?: return null
        activeCarId = car.id
        return car
    }

    /** Saves [identity] to the active car, replacing any it had. A name the user chose is kept. */
    fun saveToActive(identity: CarIdentity): CarProfile {
        updateActive {
            it.copy(identityKey = identity.key, name = if (it.name == DEFAULT_NAME) cleanName(identity.suggestedName) else it.name)
        }
        return active
    }

    /** Saves [identity] as a new car, which starts from the active car's speed source. */
    fun saveAsNew(identity: CarIdentity): CarProfile {
        val current = active
        val car = CarProfile(
            id = newId(),
            name = cleanName(identity.suggestedName),
            identityKey = identity.key,
            input = current.input,
            obdAddress = current.obdAddress,
        )
        saved += car
        activeCarId = car.id
        return car
    }

    private fun cleanName(name: String) = name.trim().take(MAX_NAME_LENGTH).trim().ifEmpty { DEFAULT_NAME }

    companion object {
        const val DEFAULT_NAME = "My car"

        /** The name box takes this many characters, and a name the app suggests is cut to the same. */
        const val MAX_NAME_LENGTH = 40
    }
}

/** Reads and writes saved cars. Anything unreadable gives null rather than a half-loaded list. */
object CarProfileJson {
    private const val VERSION = 1

    data class Saved(val cars: List<CarProfile>, val activeId: String?)

    fun encode(cars: List<CarProfile>, activeId: String): String {
        val array = JSONArray()
        cars.forEach { array.put(encodeCar(it)) }
        return JSONObject()
            .put("version", VERSION)
            .put("activeId", activeId)
            .put("cars", array)
            .toString()
    }

    fun decode(text: String): Saved? = try {
        val root = JSONObject(text)
        val array = root.getJSONArray("cars")
        Saved(
            // One car that can't be read is skipped, not taken as a reason to drop all the others:
            // the next save would write over them.
            cars = (0 until array.length()).mapNotNull { i ->
                try {
                    decodeCar(array.getJSONObject(i))
                } catch (_: JSONException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            },
            activeId = root.optString("activeId").ifEmpty { null },
        )
    } catch (_: JSONException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun encodeCar(car: CarProfile): JSONObject {
        val json = JSONObject()
            .put("id", car.id)
            .put("name", car.name)
            .put("input", car.input.name)
            .put("peakAccel", car.peaks.accel)
            .put("peakBrake", car.peaks.brake)
            .put("peakLeft", car.peaks.left)
            .put("peakRight", car.peaks.right)
            .put("themeAccent", car.theme.accent)
            .put("themeBackground", car.theme.background)
            .put("themePanel", car.theme.panel)
        car.identityKey?.let { json.put("identityKey", it) }
        car.obdAddress?.let { json.put("obdAddress", it) }
        car.bluetoothAddress?.let { json.put("bluetoothAddress", it) }
        car.bluetoothName?.let { json.put("bluetoothName", it) }
        car.mount?.let { mount ->
            json.put("mountUp", encodeVector(mount.up))
            mount.forward?.let { json.put("mountForward", encodeVector(it)) }
        }
        json.put("learned", encodeLearned(car.learned))
        return json
    }

    private fun encodeLearned(learned: LearnedCar): JSONObject {
        val s = learned.stillness
        val json = JSONObject()
            .put("parkedForce", encodeStats(s.parkedForce))
            .put("parkedGyro", encodeStats(s.parkedGyro))
            .put("rollingForce", encodeStats(s.rollingForce))
            .put("rollingGyro", encodeStats(s.rollingGyro))
        learned.carLag?.let { json.put("carLag", it) }
        learned.gpsLag?.let { json.put("gpsLag", it) }
        learned.carScale?.let { json.put("carScale", it) }
        return json
    }

    private fun decodeLearned(json: JSONObject?): LearnedCar {
        if (json == null) return LearnedCar()
        fun stats(name: String) = json.optJSONArray(name)?.let(::decodeStats) ?: RunningStats()
        fun number(name: String) = if (json.has(name)) json.optDouble(name).takeIf { it.isFinite() } else null
        return LearnedCar(
            stillness = StillnessStats(stats("parkedForce"), stats("parkedGyro"), stats("rollingForce"), stats("rollingGyro")),
            carLag = number("carLag"),
            gpsLag = number("gpsLag"),
            carScale = number("carScale"),
        )
    }

    private fun encodeStats(s: RunningStats) = JSONArray().put(s.count).put(s.mean).put(s.m2)

    private fun decodeStats(a: JSONArray) = RunningStats(a.getDouble(0), a.getDouble(1), a.getDouble(2))

    private fun decodeCar(json: JSONObject) = CarProfile(
        id = json.getString("id"),
        name = json.getString("name"),
        identityKey = json.optString("identityKey").ifEmpty { null },
        // A source this version doesn't know (saved by a newer one) falls back to the phone's GPS.
        input = SpeedInput.entries.firstOrNull { it.name == json.optString("input") } ?: SpeedInput.PHONE,
        obdAddress = json.optString("obdAddress").ifEmpty { null },
        bluetoothAddress = json.optString("bluetoothAddress").ifEmpty { null },
        bluetoothName = json.optString("bluetoothName").ifEmpty { null },
        mount = json.optJSONArray("mountUp")?.let { up ->
            MountCalibration(decodeVector(up), json.optJSONArray("mountForward")?.let(::decodeVector))
        },
        peaks = Peaks(
            accel = json.optDouble("peakAccel", 0.0),
            brake = json.optDouble("peakBrake", 0.0),
            left = json.optDouble("peakLeft", 0.0),
            right = json.optDouble("peakRight", 0.0),
        ),
        theme = CarTheme(
            accent = json.optInt("themeAccent", CarTheme.DEFAULT.accent),
            background = json.optInt("themeBackground", CarTheme.DEFAULT.background),
            panel = json.optInt("themePanel", CarTheme.DEFAULT.panel),
        ),
        learned = decodeLearned(json.optJSONObject("learned")),
    )

    private fun encodeVector(v: Vec3) = JSONArray().put(v.x).put(v.y).put(v.z)

    private fun decodeVector(a: JSONArray) = Vec3(a.getDouble(0), a.getDouble(1), a.getDouble(2))
}
