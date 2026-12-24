package dev.stow.backup.engine

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MessageFormatsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class Found : MessageSink {
        val messages = mutableListOf<PhoneMessage>()
        val calls = mutableListOf<CallLogExportRecord>()
        var unreadable = 0
        val attachments = mutableListOf<ByteArray>()
        override fun message(message: PhoneMessage) {
            messages += message
            message.mms?.attachments?.forEach { a -> attachments += a.open().use { it.readBytes() } }
        }
        override fun call(call: CallLogExportRecord) { calls += call }
        override fun unreadable() { unreadable++ }
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): File = temp.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { out ->
            for ((name, data) in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(data)
                out.closeEntry()
            }
        }
    }

    @Test
    fun readsSmsImportExportZip() {
        val lines = """
            {"_id":"1","address":"+491701234567","date":"1700000000123","type":"2","read":"1","body":"Hi \"there\"\n😀"}
            {"_id":"9","date":"1700000100","msg_box":"1","read":"0","m_type":"132","sub":"Gr\u00c3\u00bc\u00c3\u009fe","__sender_address":{"address":"+1555","type":"137"},"__recipient_addresses":[{"address":"insert-address-token","type":"151"},{"address":"+1666","type":"151"}],"__parts":[{"ct":"application/smil","text":"<smil/>"},{"ct":"text/plain","text":"look"},{"ct":"image/jpeg","name":"a.jpg","_data":"/data/user_de/0/com.android.providers.telephony/app_parts/PART_1"},{"ct":"image/png","_data":"/x/PART_GONE"}]}
            {"_id":"10","date":"1700000200","m_type":"130"}
        """.trimIndent()
        val file = zip("messages.ndjson" to lines.toByteArray(), "data/PART_1" to byteArrayOf(1, 2, 3))
        assertEquals(ForeignBackup.MESSAGES, MessageFormats.kindOf(file))
        val found = Found().also { MessageFormats.readForeign(file, true, it) }
        assertEquals(0, found.unreadable)
        val (sms, mms) = found.messages
        assertEquals("Hi \"there\"\n😀", sms.text)
        assertEquals(1700000000123L, sms.dateMs)
        assertEquals(2, sms.box)
        assertEquals(1700000100000L, mms.dateMs)
        assertEquals(false, mms.read)
        assertEquals("look", mms.text)
        assertEquals("Grüße", mms.mms!!.subject)
        assertEquals("+1555", mms.mms!!.from)
        assertEquals(listOf("+1666"), mms.mms!!.to)
        assertEquals(1, mms.mms!!.missingAttachments)
        assertEquals(listOf(1, 2, 3), found.attachments.single().map { it.toInt() })
    }

    @Test
    fun readsCallsAndStopsQuietlyAtDamage() {
        val calls = temp.newFile().apply {
            writeText("""[{"number":"123","date":"1700000000000","duration":"61","type":"3","name":"Bo"},{"number":"4","date":"17000""")
        }
        assertEquals(ForeignBackup.CALLS, MessageFormats.kindOf(calls))
        val found = Found().also { MessageFormats.readForeign(calls, true, it) }
        assertEquals(CallLogExportRecord("123", "Bo", 1700000000000L, 61, 3), found.calls.single())
        assertEquals(1, found.unreadable)
    }

    @Test
    fun otherFilesAreRefused() {
        for (text in listOf("", "hello", "{}", "<html></html>", "[1,2]")) {
            assertEquals(text, ForeignBackup.UNKNOWN, MessageFormats.kindOf(temp.newFile().apply { writeText(text) }))
        }
        assertEquals(ForeignBackup.UNKNOWN, MessageFormats.kindOf(zip("a.txt" to ByteArray(1))))
        assertEquals(ForeignBackup.MESSAGES, MessageFormats.kindOf(temp.newFile().apply { writeText("\uFEFF<?xml version='1.0'?><smses count=\"1\">") }))
        assertEquals(ForeignBackup.CALLS, MessageFormats.kindOf(temp.newFile().apply { writeText("<?xml version='1.0'?>\n<calls count=\"1\">") }))
    }

    @Test
    fun restoredFoldersCannotReachOutsideThemselves() {
        val folder = temp.newFolder("Messages")
        File(folder, "MMS").mkdirs()
        File(folder, "MMS/7-cat.jpg").writeBytes(byteArrayOf(9))
        temp.newFile("secret.jpg").writeBytes(byteArrayOf(1))
        File(folder, "mms_messages.json").writeText(
            """[{"id":1,"threadId":1,"dateMs":5000,"type":1,"read":1,"subject":"","text":"t","from":"+1","to":[],
               "attachments":["MMS/7-cat.jpg","../secret.jpg"],"attachmentTypes":["image/jpeg","image/jpeg"]},
               {"id":2,"threadId":1,"dateMs":6000,"type":1,"read":1,"subject":"","text":"","from":"+1","to":[],"attachments":[],"notDownloaded":true}]"""
        )
        val found = Found().also { MessageFormats.readStowFolder(folder, it) }
        val message = found.messages.single()
        assertEquals(listOf("cat.jpg"), message.mms!!.attachments.map { it.name })
        assertEquals(1, message.mms!!.missingAttachments)
    }

    @Test
    fun numbersMatchWithAndWithoutCountryCode() {
        assertEquals(MessageImporter.numberKey("+49 170 1234567"), MessageImporter.numberKey("0170-1234567"))
        assertNotEquals(MessageImporter.numberKey("+49 170 1234567"), MessageImporter.numberKey("+49 170 1234568"))
        assertEquals("mybank", MessageImporter.numberKey("MyBank"))
        assertEquals("12345", MessageImporter.numberKey("12345"))
    }

    @Test
    fun unsentMessagesNeverGoOut() {
        assertEquals(listOf(5, 1, 2, 3, 5, 5, 5), (0..6).map(MessageImporter::safeBox))
    }

    @Test
    fun understandsTheNoticeOfAWaitingMms() {
        val out = ByteArrayOutputStream()
        fun b(vararg v: Int) = v.forEach(out::write)
        fun t(s: String) { out.write(s.toByteArray()); out.write(0) }
        b(0x8C, 0x82, 0x98); t("T123")
        b(0x8D, 0x92)
        b(0x89, 0x1F, 0x1A, 0x80, 0x18, 0xEA); t("+15551234/TYPE=PLMN"); b(0, 0, 0)
        b(0x96, 0x06, 0xEA); t("Gr\u00fc")
        b(0x8A, 0x80, 0x8F, 0x81, 0x86, 0x80)
        b(0x8E, 0x03, 0x01, 0x00, 0x00)
        b(0x88, 0x05, 0x81, 0x03, 0x02, 0xA3, 0x00)
        b(0x83); t("http://mmsc/abc")
        val notice = MmsNotice.parse(out.toByteArray())!!
        assertEquals("http://mmsc/abc", notice.location)
        assertEquals("T123", notice.transactionId)
        assertEquals("+15551234", notice.from)
        assertEquals("Gr\u00fc", notice.subject)
        assertEquals(65536L, notice.sizeBytes)
        assertEquals(0x2A300L, notice.expiry)
        assertEquals(true, notice.expiryIsRelative)
        assertEquals(0x12, notice.version)
        for (cut in 0 until out.size() - 1) assertNull(MmsNotice.parse(out.toByteArray().copyOf(cut)))
    }
}
