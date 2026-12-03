package com.mojtaba.simcallrecorder.export

import android.app.Activity
import android.content.ContentProvider
import android.content.Intent
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import android.os.ParcelFileDescriptor
import android.content.pm.ProviderInfo
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import kotlinx.coroutines.test.runTest
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowContentResolver
import com.mojtaba.simcallrecorder.library.ImportedAudioStore

@RunWith(RobolectricTestRunner::class)
class AudioDocumentExporterContentResolverTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun createDocumentContractRequestsAnExplicitOpenableWavDestination() {
        val context = RuntimeEnvironment.getApplication()
        val intent = ActivityResultContracts.CreateDocument("audio/wav")
            .createIntent(context, "recording-20261203-100000-sim1.wav")

        assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.action)
        assertEquals("audio/wav", intent.type)
        assertEquals("recording-20261203-100000-sim1.wav", intent.getStringExtra(Intent.EXTRA_TITLE))
        assertEquals(true, intent.categories?.contains(Intent.CATEGORY_OPENABLE))
        assertNull(ActivityResultContracts.CreateDocument("audio/wav").parseResult(Activity.RESULT_CANCELED, null))
    }

    @Test
    fun openDocumentContractRequestsUserSelectedOpenableAudioAndRepresentsCancellation() {
        val context = RuntimeEnvironment.getApplication()
        val contract = ActivityResultContracts.OpenDocument()
        val intent = contract.createIntent(context, arrayOf("audio/*"))

        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertEquals("*/*", intent.type)
        assertArrayEquals(arrayOf("audio/*"), intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES))
        assertEquals(true, intent.categories?.contains(Intent.CATEGORY_OPENABLE))
        assertNull(contract.parseResult(Activity.RESULT_CANCELED, null))
    }

    @Test
    fun importedAudioStoreCopiesASelectedContentProviderDocumentIntoPrivateStorage() = runTest {
        val sourceBytes = pcmWav()
        val selectedDocument = temporaryFolder.newFile("selected.wav").apply { writeBytes(sourceBytes) }
        val context = RuntimeEnvironment.getApplication()
        val resolver = context.contentResolver
        val provider = FileBackedDocumentProvider(selectedDocument)
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        ShadowContentResolver.registerProviderInternal(AUTHORITY, provider)
        val store = ImportedAudioStore(File(temporaryFolder.root, "private-library"))

        val imported = store.importDocument(Uri.parse("content://$AUTHORITY/selected.wav"), resolver)
        val storedFile = store.fileFor(imported.id)

        assertEquals("selected.wav", imported.displayName)
        assertEquals(sha256(sourceBytes), imported.sha256)
        assertArrayEquals(sourceBytes, storedFile!!.readBytes())
        assertEquals(imported, store.list().single())
        assertArrayEquals(sourceBytes, selectedDocument.readBytes())
    }

    @Test
    fun contentResolverAdapterWritesAndReadsBackTheUserSelectedDocument() = runTest {
        val sourceBytes = pcmWav()
        val source = temporaryFolder.newFile("source.wav").apply { writeBytes(sourceBytes) }
        val destination = File(temporaryFolder.root, "destination.wav")
        val context = RuntimeEnvironment.getApplication()
        val resolver = context.contentResolver
        val provider = FileBackedDocumentProvider(destination)
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        ShadowContentResolver.registerProviderInternal(AUTHORITY, provider)

        val receipt = AudioDocumentExporter(resolver).export(
            source = source,
            expectedSha256 = sha256(sourceBytes),
            destination = Uri.parse("content://$AUTHORITY/export.wav"),
            expectedDataBytes = 32_000L,
            expectedSampleRateHz = 16_000,
            expectedChannelCount = 1,
            expectedDurationMillis = 1_000L,
        )

        assertEquals(sourceBytes.size.toLong(), receipt.byteCount)
        assertEquals(sha256(sourceBytes), receipt.sha256)
        assertArrayEquals(sourceBytes, destination.readBytes())
        assertArrayEquals(sourceBytes, source.readBytes())
    }

    private class FileBackedDocumentProvider(
        private val destination: File,
    ) : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun getType(uri: Uri): String = "audio/wav"

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply {
            addRow(arrayOf("selected.wav"))
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val flags = if (mode.contains("w")) {
                ParcelFileDescriptor.MODE_READ_WRITE or
                    ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_TRUNCATE
            } else {
                ParcelFileDescriptor.MODE_READ_ONLY
            }
            return try {
                ParcelFileDescriptor.open(destination, flags)
            } catch (failure: Exception) {
                throw FileNotFoundException(failure.message)
            }
        }
    }

    private fun pcmWav(): ByteArray {
        val payload = ByteArray(32_000) { index -> (index % 127).toByte() }
        return ByteBuffer.allocate(44 + payload.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + payload.size)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(16_000)
            putInt(32_000)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(payload.size)
            put(payload)
        }.array()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val AUTHORITY = "com.mojtaba.simcallrecorder.testdocuments"
    }
}
