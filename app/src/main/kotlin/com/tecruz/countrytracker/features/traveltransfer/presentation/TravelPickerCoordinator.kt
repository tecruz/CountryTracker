package com.tecruz.countrytracker.features.traveltransfer.presentation

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContracts
import java.util.Locale

/**
 * Owns the SAF launcher registrations for one transfer host.
 *
 * Every picker invocation is registered under a key derived from its kind and
 * invocation identity, so a callback always carries the identity it was
 * created for. Registrations are explicitly unregistered on lifecycle clean-up
 * or when their request is retired; registering the same identity again
 * during a configuration change restores the outstanding request instead of
 * creating a second one.
 *
 * Abandoning an in-flight request keeps its callback registered in discard
 * mode until a late result arrives. Unregistering immediately would make the
 * ActivityResultRegistry retain the result intent (including its document URI)
 * in its saved pending-results bundle forever, because an invocation identity
 * is never reused.
 */
class TravelPickerCoordinator(
    private val registry: ActivityResultRegistry,
    private val onResult: (PickerKind, String, TravelPickerResult) -> Unit,
    private val onLaunchFailure: (PickerKind, String) -> Unit,
    private val onAbandoned: (PickerKind, String) -> Unit = { _, _ -> },
) {

    private sealed interface Registration {
        val identity: String
        val launcher: ActivityResultLauncher<*>

        data class Export(override val identity: String, override val launcher: ActivityResultLauncher<String>) :
            Registration

        data class Import(
            override val identity: String,
            override val launcher: ActivityResultLauncher<Array<String>>,
        ) : Registration
    }

    private val exportContract = ActivityResultContracts.CreateDocument("application/json")
    private val importContract = ActivityResultContracts.OpenDocument()
    private val registrations = mutableMapOf<String, Registration>()
    private val abandoned = mutableSetOf<String>()

    fun register(kind: PickerKind, identity: String) {
        if (registrations.containsKey(identity)) return
        val key = registrationKey(kind, identity)
        registrations[identity] = when (kind) {
            PickerKind.EXPORT -> Registration.Export(
                identity = identity,
                launcher = registry.register(key, exportContract) { uri: Uri? ->
                    deliver(kind, identity, uri)
                },
            )
            PickerKind.IMPORT -> Registration.Import(
                identity = identity,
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
     * stored in saved state, and is unregistered once that result arrives (or
     * with [unregisterAll] on lifecycle destruction).
     */
    fun abandon(identity: String) {
        if (registrations.containsKey(identity)) abandoned += identity
    }

    fun unregister(identity: String) {
        abandoned -= identity
        registrations.remove(identity)?.launcher?.unregister()
    }

    fun unregisterAll() {
        registrations.values.forEach { it.launcher.unregister() }
        registrations.clear()
        abandoned.clear()
    }

    fun isRegistered(identity: String): Boolean = registrations.containsKey(identity)

    private fun deliver(kind: PickerKind, identity: String, uri: Uri?) {
        if (identity in abandoned) {
            // Late result for an abandoned invocation: consume, drop, retire,
            // and let the owner forget the persisted identity.
            unregister(identity)
            onAbandoned(kind, identity)
            return
        }
        onResult(
            kind,
            identity,
            if (uri == null) TravelPickerResult.Cancelled else TravelPickerResult.Selected(uri.toString()),
        )
    }

    companion object {
        val IMPORT_MIME_TYPES: Array<String> = arrayOf(
            "application/json",
            "text/json",
            "text/plain",
            "application/octet-stream",
        )

        fun registrationKey(kind: PickerKind, identity: String): String =
            "travel-transfer-${kind.name.lowercase(Locale.ROOT)}-$identity"
    }
}
