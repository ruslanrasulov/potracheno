package ru.potracheno

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.potracheno.adapter.out.*
import java.io.ByteArrayOutputStream
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class DocumentsTest {
    @Test fun inaccessible() = runBlocking {
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        val documents = AndroidDocuments(resolver)
        val inaccessible = "content://com.android.externalstorage.documents/document/primary%3Arestricted.txt"
        assertTrue(documents.read(inaccessible).errors.isNotEmpty())
        assertTrue(runCatching {
            documents.contents("content://com.android.externalstorage.documents/tree/primary%3Arestricted")
        }.isFailure)
    }

    @Test fun failedClose() {
        val stream = object : ByteArrayOutputStream() {
            override fun close() { throw IOException() }
        }
        assertTrue(runCatching { writeDocument(stream, byteArrayOf(1)) }.exceptionOrNull() is IOException)
        assertEquals(1, stream.size())
    }
}
