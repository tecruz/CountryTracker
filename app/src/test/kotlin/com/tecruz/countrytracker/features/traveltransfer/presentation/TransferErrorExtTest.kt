package com.tecruz.countrytracker.features.traveltransfer.presentation

import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.features.traveltransfer.domain.TransferError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferErrorExtTest {

    private val allErrors = listOf(
        TransferError.PickerUnavailable,
        TransferError.DocumentReadFailed,
        TransferError.DocumentWriteFailed,
        TransferError.FileTooLarge,
        TransferError.InvalidEncoding,
        TransferError.InvalidJson,
        TransferError.WrongFormat,
        TransferError.UnsupportedVersion,
        TransferError.InvalidRecord,
        TransferError.DuplicateCode,
        TransferError.DuplicateMember,
        TransferError.InvalidLocalRecords,
        TransferError.CatalogUnavailable,
        TransferError.DatabaseFailure,
        TransferError.DataChanged,
        TransferError.EditInProgress,
        TransferError.ImportInProgress,
        TransferError.ReplaceNotAllowed,
        TransferError.UncertainCompletion,
    )

    @Test
    fun `every error maps to a non-zero string resource`() {
        allErrors.forEach { error ->
            val text = error.toUiText()
            assertTrue("$error mapped to $text", text is UiText.StringResource)
            assertTrue((text as UiText.StringResource).resourceId != 0)
        }
    }

    @Test
    fun `distinct errors use distinct messages`() {
        val ids = allErrors.map { (it.toUiText() as UiText.StringResource).resourceId }

        assertEquals(allErrors.size, ids.distinct().size)
    }

    @Test
    fun `interrupted operations map to operation-specific text`() {
        assertEquals(
            2,
            listOf(
                TravelFailure.Interrupted(TransferOperation.EXPORT),
                TravelFailure.Interrupted(TransferOperation.IMPORT),
            ).map { (it.toUiText() as UiText.StringResource).resourceId }.distinct().size,
        )
    }
}
