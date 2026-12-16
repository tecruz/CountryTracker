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
 */
class TravelPickerCoordinator(
    private val registry: ActivityResultRegistry,
    private val onResult: (PickerKind, String, TravelPickerResult) -> Unit,
    private val onLaunchFailure: (PickerKind, String) -> Unit,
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

    fun unregister(identity: String) {
        registrations.remove(identity)?.launcher?.unregister()
    }

    fun unregisterAll() {
        registrations.values.forEach { it.launcher.unregister() }
        registrations.clear()
    }

    fun isRegistered(identity: String): Boolean = registrations.containsKey(identity)

    private fun deliver(kind: PickerKind, identity: String, uri: Uri?) {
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
