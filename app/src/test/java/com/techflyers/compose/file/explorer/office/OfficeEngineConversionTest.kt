package com.techflyers.compose.file.explorer.office

import com.techflyers.compose.file.explorer.screen.viewer.document.shouldDisplayPdf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OfficeEngineConversionTest {

    @Test
    fun classifyConversionResult_mapsNullAndEmptyErrorToUnavailable() {
        assertEquals(
            OfficeEngine.ConversionOutcome.Unavailable,
            OfficeEngine.classifyConversionResult(null)
        )
        assertEquals(
            OfficeEngine.ConversionOutcome.Unavailable,
            OfficeEngine.classifyConversionResult(OfficeEngineClient.Result(pdf = null, error = null))
        )
        assertEquals(
            OfficeEngine.ConversionOutcome.Unavailable,
            OfficeEngine.classifyConversionResult(OfficeEngineClient.Result(pdf = null, error = "   "))
        )
    }

    @Test
    fun classifyConversionResult_prefersPdfWhenPresent() {
        val file = File("dummy.pdf")
        val outcome = OfficeEngine.classifyConversionResult(
            OfficeEngineClient.Result(pdf = file, error = "ignored", needsPassword = true)
        )
        assertTrue(outcome is OfficeEngine.ConversionOutcome.Success)
        assertSame(file, (outcome as OfficeEngine.ConversionOutcome.Success).file)
    }

    @Test
    fun classifyConversionResult_propagatesPasswordRequiredAndError() {
        assertEquals(
            OfficeEngine.ConversionOutcome.PasswordRequired("Password required"),
            OfficeEngine.classifyConversionResult(
                OfficeEngineClient.Result(pdf = null, error = "Password required", needsPassword = true)
            )
        )
        assertEquals(
            OfficeEngine.ConversionOutcome.PasswordRequired(null),
            OfficeEngine.classifyConversionResult(
                OfficeEngineClient.Result(pdf = null, error = null, needsPassword = true)
            )
        )
    }

    @Test
    fun classifyConversionResult_propagatesConversionFailureError() {
        assertEquals(
            OfficeEngine.ConversionOutcome.Failed("LibreOffice conversion timed out"),
            OfficeEngine.classifyConversionResult(
                OfficeEngineClient.Result(
                    pdf = null,
                    error = "LibreOffice conversion timed out",
                    needsPassword = false
                )
            )
        )
    }

    @Test
    fun shouldDisplayPdf_blocksMountingWhilePasswordRequiredOrDialogOpen() {
        assertFalse(shouldDisplayPdf(hasActivePdf = false, passwordRequired = false, showPasswordDialog = false))
        assertFalse(shouldDisplayPdf(hasActivePdf = true, passwordRequired = true, showPasswordDialog = false))
        assertFalse(shouldDisplayPdf(hasActivePdf = true, passwordRequired = false, showPasswordDialog = true))
        assertFalse(shouldDisplayPdf(hasActivePdf = true, passwordRequired = true, showPasswordDialog = true))
        assertTrue(shouldDisplayPdf(hasActivePdf = true, passwordRequired = false, showPasswordDialog = false))
    }
}
