package com.tecruz.countrytracker.features.traveltransfer.presentation

import android.app.Activity
import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContracts
import java.util.Locale

/**
 * Owns the SAF launcher registrations for one transfer host.
 *
 * Every picker invocation is registered under a key derived from its kind and
 * invocation identity, so a callback always carries the identity it was
 * created for. Registering the same identity again during a configuration
 * change restores the outstanding request instead of creating a second one.
 *
 * A delivered request is retired only after AndroidX has finished dispatching
 * it: [ActivityResultRegistry] removes the launched key *after* invoking the
 * callback, and unregistering from inside the callback would therefore keep
 * the request-code mapping (and any later duplicate result) saved forever.
 * Retirement is posted to the main queue instead.
 *
 * An abandoned request keeps its callback in discard mode until a late result
 * arrives, because unregistering an in-flight request would leave its
 * request-code mapping behind. When an abandoned identity is dropped from the
 * bounded persisted set, its launched request is first completed with a
 * synthetic cancellation so no result can become an orphaned pending intent.
 */
class TravelPickerCoordinator(
    private val registry: ActivityResultRegistry,
    private val onResult: (PickerKind, String, TravelPickerResult) -> Unit,
    private val onLaunchFailure: (PickerKind, String) -> Unit,
    private val onAbandoned: (PickerKind, String) -> Unit = { _, _ -> },
    private val post: (() -> Unit) -> Unit = { task ->
        Handler(Looper.getMainLooper()).post(task)
    },
) {

    private sealed interface Registration {
        val identity: String
        val key: String
        val launcher: ActivityResultLauncher<*>

        data class Export(
            override val identity: String,
            override val key: String,
            override val launcher: ActivityResultLauncher<String>,
        ) : Registration

        data class Import(
            override val identity: String,
            override val key: String,
            override val launcher: ActivityResultLauncher<Array<String>>,
        ) : Registration
    }

    private val exportContract = ActivityResultContracts.CreateDocument("application/json")
    private val importContract = ActivityResultContracts.OpenDocument()
    private val registrations = LinkedHashMap<String, Registration>()

    /** Identities whose next result must be consumed without advancing the workflow. */
    private val discarded = LinkedHashSet<String>()

    /** Delivered identities whose request-code mapping is removed by [post]. */
    private val retiring = mutableSetOf<String>()

    /**
     * Registers [identity], optionally already in discard mode.
     *
     * Discard mode is established *before* the registration because
     * [ActivityResultRegistry.register] synchronously delivers a pending result
     * for the key before returning the launcher.
     */
    fun register(kind: PickerKind, identity: String, discard: Boolean = false) {
        if (discard) discarded += identity
        if (registrations.containsKey(identity)) return
        val key = registrationKey(kind, identity)
        registrations[identity] = when (kind) {
            PickerKind.EXPORT -> Registration.Export(
                identity = identity,
                key = key,
                launcher = registry.register(key, exportContract) { uri: Uri? ->
                    deliver(kind, identity, uri)
                },
            )
            PickerKind.IMPORT -> Registration.Import(
                identity = identity,
                key = key,
                launcher = registry.register(key, importContract) { uri: Uri? ->
                    deliver(kind, identity, uri)
                },
            )
        }
    }

    /**
     * Launches the outstanding request, registering it first when necessary.
     * Returns false and retires the identity when no picker activity exists.
     */
    fun launch(kind: PickerKind, identity: String, suggestedName: String): Boolean {
        register(kind, identity)
        // A restored pending result may have been delivered synchronously during
        // registration; launching again would repeat the user's choice.
        if (identity in retiring) return true
        return try {
            when (val registration = registrations[identity]) {
                is Registration.Export -> {
                    registration.launcher.launch(suggestedName)
                    true
                }
                is Registration.Import -> {
                    registration.launcher.launch(IMPORT_MIME_TYPES)
                    true
                }
                null -> false
            }
        } catch (_: ActivityNotFoundException) {
            unregister(identity)
            onLaunchFailure(kind, identity)
            false
        }
    }

    /**
     * Retires a request that will never be used again. The registration stays
     * alive in discard mode so a late result is consumed instead of being
     * stored in saved state, and is unregistered once that result arrives.
     */
    fun abandon(identity: String) {
        if (identity !in registrations || identity in retiring) return
        discarded += identity
    }

    /** Fully retires [identity]: any launched request is completed first. */
    fun unregister(identity: String) {
        completeLaunchedIfSafe(identity)
        removeRegistration(identity)
    }

    /**
     * Retires every registration outside [identities]. An evicted abandoned
     * request is completed with a synthetic cancellation first, so its
     * launched key and request-code mapping do not survive in saved state.
     */
    fun retainOnly(identities: Set<String>) {
        registrations.keys.filterNot { it in identities }.forEach(::unregister)
    }

    /** Host teardown: mappings stay so a recreated host can consume the result. */
    fun unregisterAll() {
        registrations.keys.toList().forEach(::removeRegistration)
        discarded.clear()
        retiring.clear()
    }

    fun isRegistered(identity: String): Boolean = registrations.containsKey(identity)

    private fun deliver(kind: PickerKind, identity: String, uri: Uri?) {
        if (identity in retiring) {
            // Duplicate delivery before the posted retirement ran: drop it.
            post { unregister(identity) }
            return
        }
        val abandonedResult = discarded.remove(identity)
        retiring += identity
        // doDispatch removes the launched key only after this callback returns.
        post { unregister(identity) }
        if (abandonedResult) {
            onAbandoned(kind, identity)
        } else {
            onResult(
                kind,
                identity,
                if (uri == null) TravelPickerResult.Cancelled else TravelPickerResult.Selected(uri.toString()),
            )
        }
    }

    /**
     * AndroidX keeps a launched key until a result is dispatched. A restored
     * registry can still carry that key after [register] synchronously consumed
     * a pending result, so a cancellation is dispatched before removal. It is
     * only safe when the callback is discarded or already retiring and
     * therefore cannot advance the workflow.
     */
    private fun completeLaunchedIfSafe(identity: String) {
        val registration = registrations[identity] ?: return
        if (identity !in discarded && identity !in retiring) return
        val saved = Bundle()
        registry.onSaveInstanceState(saved)
        if (registration.key !in saved.getStringArrayList(SAVED_LAUNCHED_KEYS).orEmpty()) return
        val requestCode = requestCodeFor(saved, registration.key) ?: return
        registry.dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
    }

    private fun removeRegistration(identity: String) {
        discarded -= identity
        retiring -= identity
        registrations.remove(identity)?.launcher?.unregister()
    }

    private fun requestCodeFor(saved: Bundle, key: String): Int? {
        val keys = saved.getStringArrayList(SAVED_REGISTERED_KEYS) ?: return null
        val requestCodes = saved.getIntegerArrayList(SAVED_REGISTERED_REQUEST_CODES) ?: return null
        val index = keys.indexOf(key)
        return if (index >= 0) requestCodes.getOrNull(index) else null
    }

    companion object {
        val IMPORT_MIME_TYPES: Array<String> = arrayOf(
            "application/json",
            "text/json",
            "text/plain",
            "application/octet-stream",
        )

        // Activity 1.13.0 ActivityResultRegistry saved-state keys.
        private const val SAVED_REGISTERED_KEYS = "KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS"
        private const val SAVED_REGISTERED_REQUEST_CODES = "KEY_COMPONENT_ACTIVITY_REGISTERED_RCS"
        private const val SAVED_LAUNCHED_KEYS = "KEY_COMPONENT_ACTIVITY_LAUNCHED_KEYS"

        fun registrationKey(kind: PickerKind, identity: String): String =
            "travel-transfer-${kind.name.lowercase(Locale.ROOT)}-$identity"
    }
}
