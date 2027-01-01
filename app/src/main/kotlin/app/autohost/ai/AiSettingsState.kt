package app.autohost.ai

import app.autohost.core.llm.ProviderProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * P14-06 (S32, UI_SPEC §10): the AI settings state — pure and synchronous so JVM tests pin
 * every rule:
 *
 *  - the master switch is OFF by default and can only turn ON through the DATA-Egress
 *    DISCLOSURE (the pending gate; refusing the disclosure leaves everything off);
 *  - provider profiles CRUD: the reserved `__host__` scope can never be created (P13-05);
 *  - the API key is entered once and NEVER shown again — the state carries only PRESENCE;
 *  - the per-provider screenshot switch (the profile's own `sendScreenshots`, INT-V3) is OFF by default; keep-transcripts OFF; the
 *    cleartext-loopback switch sits under advanced (off by default);
 *  - "test connection" goes through the [ConnectionTester] seam (the production impl builds the
 *    real gateway; the tests script it) and never stores the key value in the result.
 */
class AiSettingsState(private val keys: KeyStore, private val tester: ConnectionTester) {

    /** The key seam (:app implements over AppProfileStore / SecretStore). */
    interface KeyStore {
        suspend fun put(profileId: String, value: String)
        suspend fun delete(profileId: String)
        suspend fun has(profileId: String): Boolean
    }

    fun interface ConnectionTester {
        data class Result(val ok: Boolean, val message: String)

        suspend fun test(profile: ProviderProfile): Result
    }

    data class Model(
        val enabled: Boolean = false,
        val profiles: List<ProviderProfile> = emptyList(),
        val keyPresent: Map<String, Boolean> = emptyMap(), // presence only — NEVER the value
        val keepTranscripts: Boolean = false,
        val cleartextLoopback: Boolean = false,
        val disclosurePending: Boolean = false,
        val lastTest: Map<String, ConnectionTester.Result> = emptyMap(),
        val error: String? = null,
    )

    private val current = MutableStateFlow(Model())

    var model: Model
        get() = current.value
        private set(value) {
            current.value = value
        }

    /** Every change, for the screen to redraw from and save. While [model] was a plain field the screen was never told. */
    val changes: StateFlow<Model> = current.asStateFlow()

    /** When the user accepted the §13 disclosure — profiles created after inherit it (§3). */
    private var disclosureAcceptedAtMs: Long? = null

    fun hydrate(
        enabled: Boolean,
        profiles: List<ProviderProfile>,
        keepTranscripts: Boolean,
        cleartextLoopback: Boolean,
        keyPresence: Map<String, Boolean>,
        nowMs: Long,
    ) {
        // AI can only be on if the disclosure was accepted, maybe on an earlier visit: a model added now inherits that.
        if (enabled) disclosureAcceptedAtMs = profiles.mapNotNull { it.egressAcceptedAtMs }.minOrNull() ?: nowMs
        model = Model(
            enabled = enabled,
            profiles = profiles,
            keyPresent = keyPresence,
            keepTranscripts = keepTranscripts,
            cleartextLoopback = cleartextLoopback,
            disclosurePending = false,
        )
    }

    /** Turning the master switch ON requires the disclosure ONCE (S32: on FIRST enable); after
     *  the acceptance, toggling off and on is instant — the disclosure was already given. */
    fun setEnabled(on: Boolean) {
        if (!on) {
            model = model.copy(enabled = false, disclosurePending = false)
            return
        }
        if (disclosureAcceptedAtMs == null) {
            model = model.copy(disclosurePending = true) // the UI shows the §13 disclosure
        } else {
            model = model.copy(enabled = true, disclosurePending = false)
        }
    }

    /** The user accepted the disclosure — every existing profile is stamped (§3 egressAcceptedAt). */
    fun acceptDisclosure(nowMs: Long) {
        disclosureAcceptedAtMs = nowMs
        val stamped = model.profiles.map {
            if (it.egressAcceptedAtMs == null) it.copy(egressAcceptedAtMs = nowMs) else it
        }
        model = model.copy(enabled = true, disclosurePending = false, profiles = stamped)
    }

    /** The user refused the disclosure — nothing turns on. */
    fun declineDisclosure() {
        model = model.copy(disclosurePending = false, enabled = false)
    }

    fun upsertProfile(profile: ProviderProfile) {
        require(!ProviderProfile.isReservedProfileId(profile.id)) {
            "the reserved ${ProviderProfile.HOST_SCOPE} scope can never be a user profile"
        }
        // a profile created after the disclosure inherits the acceptance; before it, null ⇒ cannot run
        val existing = model.profiles.firstOrNull { it.id == profile.id }
        val stamped = profile.copy(
            egressAcceptedAtMs = profile.egressAcceptedAtMs ?: existing?.egressAcceptedAtMs ?: disclosureAcceptedAtMs,
        )
        val profiles = model.profiles.filterNot { it.id == profile.id } + stamped
        model = model.copy(profiles = profiles.sortedBy { it.id }, error = null)
    }

    /** A new model and, when one was typed, its key, in one step from the "Add" form. */
    suspend fun addProfile(profile: ProviderProfile, key: String) {
        upsertProfile(profile)
        if (key.isNotBlank()) saveKey(profile.id, key.trim())
    }

    /** A validation failure surfaces on the model (the screen shows it inline). */
    fun reportError(message: String) {
        model = model.copy(error = message)
    }

    suspend fun deleteProfile(profileId: String) {
        keys.delete(profileId)
        model = model.copy(
            profiles = model.profiles.filterNot { it.id == profileId },
            keyPresent = model.keyPresent - profileId,
            lastTest = model.lastTest - profileId,
        )
    }

    /** The key is stored through the seam and never kept here; only PRESENCE is recorded. */
    suspend fun saveKey(profileId: String, value: String) {
        require(model.profiles.any { it.id == profileId }) { "no profile '$profileId'" }
        keys.put(profileId, value)
        model = model.copy(keyPresent = model.keyPresent + (profileId to true))
    }

    /**
     * INT-V3 (ADR-106): the per-model pictures switch lives in the profile itself ([ProviderProfile.sendScreenshots]), the one
     * place the chat and the agent's run read it from, and it is saved with the profile. It starts off. The older separate
     * setting (`ai.screenshots.` plus the profile id) was never read by anything and is no longer read or written, so an
     * old "on" cannot count as consent for pictures.
     */
    fun setScreenshots(profileId: String, on: Boolean) {
        model = model.copy(profiles = model.profiles.map { if (it.id == profileId) it.copy(sendScreenshots = on) else it })
    }

    /**
     * INT-L1 (ADR-113): lets Python scripts ask this model (`ai.llm`). Only one model may have it on: turning it on for one
     * turns it off for every other, so a script never has to choose between models and never can. Turning it off touches no
     * other model. A switch for no model changes nothing. It is the profile's own field, so it is saved with the profile and a
     * deleted model takes it along.
     */
    fun setScripts(profileId: String, on: Boolean) {
        if (model.profiles.none { it.id == profileId }) return
        model = model.copy(
            profiles = model.profiles.map { p ->
                when {
                    p.id == profileId -> p.copy(allowScripts = on)
                    on -> p.copy(allowScripts = false)
                    else -> p
                }
            },
        )
    }

    fun setKeepTranscripts(on: Boolean) {
        model = model.copy(keepTranscripts = on)
    }

    fun setCleartextLoopback(on: Boolean) {
        model = model.copy(cleartextLoopback = on)
    }

    suspend fun testConnection(profileId: String) {
        val profile = model.profiles.firstOrNull { it.id == profileId } ?: return
        val result = tester.test(profile)
        model = model.copy(lastTest = model.lastTest + (profileId to result))
    }
}
