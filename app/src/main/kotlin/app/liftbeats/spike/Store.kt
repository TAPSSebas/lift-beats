package app.liftbeats.spike

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import app.liftbeats.design.AppStyle
import app.liftbeats.design.Palette
import app.liftbeats.design.ThemeMode
import app.liftbeats.link.GuestSession
import app.liftbeats.link.HostIdentity
import app.liftbeats.link.Invite
import app.liftbeats.settings.Via
import app.liftbeats.voice.DuckSettings
import app.liftbeats.voice.LoudnessSettings
import app.liftbeats.voice.MicChoice
import java.util.Base64

/** Private app storage, excluded from backup. Saved identities make rejoining possible without a scan. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("link", Context.MODE_PRIVATE)

    var name: String
        get() = prefs.getString("name", null) ?: Build.MODEL
        set(v) = prefs.edit { putString("name", v) }

    var lastHost: Invite?
        get() = prefs.getString("last_host", null)?.let(Invite::decode)
        set(v) = prefs.edit { putString("last_host", v?.encode()) }

    var palette: Palette
        get() = Palette.named(prefs.getString("palette", null))
        set(v) = prefs.edit { putString("palette", v.name) }

    var style: AppStyle
        get() = AppStyle.named(prefs.getString("style", null))
        set(v) = prefs.edit { putString("style", v.name) }

    var theme: ThemeMode
        get() = ThemeMode.named(prefs.getString("theme", null))
        set(v) = prefs.edit { putString("theme", v.name) }

    var duck: DuckSettings
        get() = DuckSettings().let { DuckSettings(prefs.getBoolean("duck_on", it.enabled), prefs.getInt("duck_db", it.reductionDb)) }
        set(v) = prefs.edit { putBoolean("duck_on", v.enabled); putInt("duck_db", v.reductionDb) }

    var prefer5Ghz: Boolean
        get() = prefs.getBoolean("prefer_5ghz", false)
        set(v) = prefs.edit { putBoolean("prefer_5ghz", v) }

    var haptics: Boolean
        get() = prefs.getBoolean("haptics", true)
        set(v) = prefs.edit { putBoolean("haptics", v) }

    /** Three choices about the microphone. The filters only work on an open microphone. */
    var voiceFilter: Boolean
        get() = prefs.getBoolean("voice_filter", true)
        set(v) = prefs.edit { putBoolean("voice_filter", v) }

    var echoGuard: Boolean
        get() = prefs.getBoolean("echo_guard", true)
        set(v) = prefs.edit { putBoolean("echo_guard", v) }

    var earbudTalk: Boolean
        get() = prefs.getBoolean("earbud_talk", false)
        set(v) = prefs.edit { putBoolean("earbud_talk", v) }

    var via: Via
        get() = Via.entries.firstOrNull { it.name == prefs.getString("via", null) } ?: Via.AUTO
        set(v) = prefs.edit { putString("via", v.name) }

    var openToNearby: Boolean
        get() = prefs.getBoolean("open_to_nearby", true)
        set(v) = prefs.edit { putBoolean("open_to_nearby", v) }

    var openMic: Boolean
        get() = prefs.getBoolean("open_mic", false)
        set(v) = prefs.edit { putBoolean("open_mic", v) }

    var mic: MicChoice
        get() = MicChoice.entries.firstOrNull { it.name == prefs.getString("mic", null) }
            // Before 0.7 there was only an on/off switch, and "earbuds" spoiled music while talking.
            ?: if (prefs.getBoolean("phone_mic", false)) MicChoice.PHONE else MicChoice.AUTO
        set(v) = prefs.edit { putString("mic", v.name) }

    var friendsGainDb: Int
        get() = prefs.getInt("friends_gain_db", 0)
        set(v) = prefs.edit { putInt("friends_gain_db", v) }

    var micGainDb: Int
        get() = prefs.getInt("mic_gain_db", 0)
        set(v) = prefs.edit { putInt("mic_gain_db", v) }

    var loudness: LoudnessSettings
        get() {
            val d = LoudnessSettings()
            return LoudnessSettings(
                prefs.getBoolean("loud_on", d.enabled), prefs.getInt("loud_limit", d.limitDb),
                prefs.getInt("loud_calibration", d.calibrationDb),
            )
        }
        set(v) = prefs.edit {
            putBoolean("loud_on", v.enabled); putInt("loud_limit", v.limitDb); putInt("loud_calibration", v.calibrationDb)
        }

    val guestId: ByteArray
        get() = bytes("guest_id") ?: GuestSession.newGuestId().also { save("guest_id", it) }

    val identity: HostIdentity
        get() {
            val invite = prefs.getString("my_invite", null)?.let(Invite::decode)
            val key = bytes("my_key")
            // Version 0.2 and older saved invites that are too long for a link; those are replaced.
            if (invite != null && key != null && invite.encode().startsWith("LB3")) return HostIdentity(invite, key)
            return HostIdentity.create().also {
                prefs.edit { putString("my_invite", it.invite.encode()) }
                save("my_key", it.privateKey)
            }
        }

    private fun bytes(k: String) = prefs.getString(k, null)?.let { Base64.getDecoder().decode(it) }
    private fun save(k: String, v: ByteArray) = prefs.edit { putString(k, Base64.getEncoder().encodeToString(v)) }
}
